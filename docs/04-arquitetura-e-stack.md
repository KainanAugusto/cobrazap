# 04 — Arquitetura e Stack · CobraZap

## 1. Stack (decisões e porquês)

| Camada | Escolha | Por quê |
|---|---|---|
| Backend | **Quarkus 3.x / Java 21** — monólito modular | Stack que o fundador domina; scheduler robusto (Quartz), REST client, baixo footprint |
| Banco | **PostgreSQL 16** (Flyway) | Transacional forte — dinheiro exige ACID; uma peça só de infra |
| Cache/locks | **Redis 7** | Locks distribuídos dos jobs, rate limit de envio, cache leve |
| Pagamentos | **Asaas (padrão)** — Pix dinâmico + Pix Automático via REST/API key; **Efí opcional** (mTLS) | Asaas = onboarding self-service (só API key, sem certificado) → autonomia do cliente; abstração `PixProvider` (SPI) pluga Efí/outros; conta é sempre do tenant (sem custódia) |
| WhatsApp | **Meta Cloud API (oficial)** com templates aprovados — **envio automático opcional** | Mensagem de cobrança É notificação transacional — precisa de entregabilidade e conformidade; ban aqui mata o produto. Envio automático é power-up: o default (assistido `wa.me`) opera sem Meta. Evolution API só para dev/testes |
| Frontend | **React 18 + Vite + TS + Tailwind + shadcn/ui** | Painel + telas operacionais; deploy estático (Cloudflare Pages) |
| E-mail | Resend ou SES | Transacional secundário (convites, relatórios, fallback futuro) |
| Infra | Docker Compose em VPS + Cloudflare (DNS/WAF/CDN) | Custo mínimo; especialidade do fundador |
| Observabilidade | Prometheus + Grafana + Loki + alertas | Jobs de dinheiro exigem alarme (job não rodou = receita do cliente parada) |
| CI/CD | GitHub Actions → imagem → deploy SSH | Simples |

## 2. Componentes

```mermaid
flowchart TB
  subgraph Painel
    FE[React SPA] --> API[API REST /api/v1<br/>Quarkus]
  end
  subgraph Núcleo
    API --> PG[(PostgreSQL)]
    SCHED[Scheduler Quartz<br/>jobs diários + minuto] --> ENGINE[Motor de Cobrança<br/>geração/estados/multa-juros]
    ENGINE --> PG
    ENGINE --> PIX[PixProvider<br/>Asaas adapter, Efí opcional]
    DUN[Motor de Régua<br/>agendamento de passos] --> OUTBOX[(outbox de mensagens)]
    SENDER[Sender Worker<br/>rate limit + janela] --> WA[WhatsApp Cloud API]
    OUTBOX --> SENDER
  end
  subgraph Entrada de eventos
    WHPSP[/webhook PSP/] --> INGEST[Ingestor de Eventos<br/>idempotente]
    WHMETA[/webhook Meta/] --> INGEST
    INGEST --> PG
    INGEST -->|pagamento| STOP[Parada da régua<br/>+ recibo ≤60s]
  end
  PIX --> PSPAPI[API do PSP<br/>Asaas REST / Efí mTLS]
  RECON[Reconciliação diária<br/>polling PSP] --> PIX
```

**Módulos (pacotes):** `tenancy` (auth/conta/equipe), `catalog` (pagadores/planos/contratos), `billingengine` (cobranças/estados/cálculo), `pix` (provider SPI + Asaas/Efí + `StaticBrCode` local), `dunning` (régua/agendamento), `messaging` (templates/outbox/sender/webhook Meta + canal assistido), `reconciliation`, `reporting`, `saasbilling`, `shared` (auditoria, eventos, feriados).

**Abstração de canal (RN-037):** o `dunning` materializa passos na outbox sem saber o canal. A resolução acontece no consumo:
- **`assisted`** (default universal — trial, piso Grátis e estado inicial dos pagos): passos ficam `awaiting_manual` e são servidos como tarefas na lista do dia (`GET /send-tasks`); o frontend monta o link `wa.me` com a mensagem resolvida; clique → `sent_manual`. Nenhum worker envolvido.
- **`automatic`** (pago que **optou** por conectar a Cloud API): sender worker consome a outbox e envia via Cloud API, como descrito abaixo. Enquanto o tenant não conecta, opera em `assisted` — o canal é uma flag, não um pré-requisito.

O Pix da mensagem também é resolvido por camada: `StaticBrCode` (gerado localmente da chave Pix do tenant, sem PSP — payload EMV + CRC16, ~200 linhas testadas com property tests) quando não há `psp_connection` ativa; `PixProvider` (QR dinâmico — adapter Asaas por padrão) quando há. **Consequência de deploy:** trial e piso rodam sem nenhuma credencial externa — só app + PG + Redis; conectar Asaas/Meta é opt-in do tenant.

## 3. Fluxos críticos

### 3.1 Ciclo de vida de uma cobrança (modo manual/fallback)
1. **D-10** (job diário `charge-generation`): cria `charge(scheduled)` por contrato+competência (lock Redis por tenant; chave única garante idempotência).
2. **D-3** (job `dunning-scheduler`): materializa passos da régua como `message_outbox(scheduled_for=...)`; passo D-3 pede ao `PixProvider` o QR dinâmico (`charge → issued`).
3. **Sender worker** (a cada 30s): pega mensagens vencidas dentro da janela (RN-032), agrega por pagador, envia template, grava status.
4. **Pagamento**: webhook do PSP (Asaas por padrão) → `INGEST` valida origem + idempotência (`e2eid`) → `charge → paid` → **cancela passos pendentes (RN-031)** → enfileira recibo.
5. **D+1/D+3/D+7...**: passos de atraso reemitem QR com valor atualizado (RN-012) antes do envio.

### 3.2 Pix Automático
1. Convite → `PixProvider.createRecurrence()` → link/QR de adesão → template WhatsApp.
2. Webhook "autorização ativa" → `pix_authorization(active)` → contrato entra em modo `auto`.
3. Job `pix-auto-instruction` (diário): para cobranças `scheduled` com vencimento em D+2úteis..D+10 e autorização ativa → envia instrução (`cobr`) → `charge(issued, via=pix_auto)`.
4. Webhook débito efetivado → `paid` (+recibo). Débito falho após retentativas → `overdue` → entra na régua fallback automaticamente.
5. Webhook cancelamento de autorização → RN-024.

### 3.3 Fluxo assistido (trial + piso Grátis, e pago sem Cloud API — RN-037/038/039)
1. Motor gera cobranças normalmente (idêntico ao 3.1, passos 1–2), mas os passos da outbox nascem `awaiting_manual` (canal do tenant = `assisted`).
2. Lista do dia (`GET /send-tasks?date=today`): agrega por pagador, resolve template + variáveis, gera BR Code estático com valor atualizado (multa/juros do dia) e monta `wa.me/<E164>?text=<urlencoded>`.
3. Clique do usuário → `sent_manual` + `message_log(channel='wa_link')`; desfazer disponível.
4. Baixa manual (1 clique) → cancela tarefas pendentes da cobrança (mesma mecânica atômica da RN-031, sem corrida — não há worker).
5. Upgrade para pago: flag de canal muda para `automatic`; passos futuros passam a ser consumidos pelo sender. Zero migração de dados.

### 3.4 A corrida "pagamento × envio" (RN-031 — teste obrigatório)
O sender SEMPRE relê o status da cobrança dentro da transação de claim da mensagem (`SELECT ... FOR UPDATE SKIP LOCKED` na outbox + join no status): cobrança `paid/canceled` → passo é descartado atomicamente. Isso garante ≤1 corrida perdida apenas se o pagamento chegar entre o claim e o POST na Meta (janela <2s; aceitável e monitorado).

## 4. Padrões técnicos obrigatórios

1. **Outbox pattern** para toda mensagem/efeito externo (WhatsApp, e-mail, chamadas PSP não-interativas): nada de chamar API externa dentro da transação de negócio.
2. **Idempotência tripla**: chave única de geração (RN-010), `e2eid/txid` únicos em pagamento, `Idempotency-Key` nos POSTs da API.
3. **Jobs com lease** (Redis `SET NX PX`): instância que morrer não trava o dia seguinte; toda execução registrada em `job_run` com métricas (gerou N, falhou M) e alerta se não rodar até horário-limite.
4. **Dinheiro**: `numeric(12,2)`, arredondamento HALF_EVEN, cálculo de juros pro rata die em classe única testada (property-based tests).
5. **Relógio**: tudo em UTC no banco; janelas e "dia do vencimento" calculados no timezone do tenant; feriados nacionais em tabela (`holiday`).
6. **Config regulatória** via `regulatory_params` (RN-090) com vigência — deploy não é necessário para mudança de prazo do BCB.

## 5. Infra e dimensionamento

| Fase | Setup | Custo/mês |
|---|---|---|
| MVP (≤30 tenants) | 1 VPS 4 vCPU/8GB (app+PG+Redis), 1 VPS 2GB staging, backups B2, Cloudflare free | ~R$ 250–350 |
| 100 tenants | VPS 8/16 app + PG em VPS dedicada (ou gerenciado), réplica de leitura se relatórios pesarem | ~R$ 700–1.000 |

Volumetria em 100 tenants (média 300 cobranças/mês): 30k cobranças/mês, ~150k mensagens/mês (~5k/dia) — folga enorme para 1 nó. O limite real é o rate limit da Meta por número (par de mensagens/s) → sender com fila por número.

**Backups:** WAL contínuo (pgBackRest) + dump diário para B2; RPO 5 min, RTO 1 h; restore ensaiado mensalmente. **Segredos:** SOPS+age; credenciais do PSP de cada tenant cifradas no banco (API key Asaas por padrão; certificado mTLS quando Efí) — doc 08.

## 6. Decisões registradas (ADR)

1. **Não custodiar dinheiro** (ADR-1) — liquidação na conta do PSP do próprio tenant (credenciais dele, cifradas). Elimina risco regulatório de IP e simplifica venda ("o dinheiro cai direto na SUA conta").
2. **Cloud API oficial, não Evolution, para o envio automático** (ADR-2) — quando o tenant liga o automático, cobrança é o coração e ban de número = produto morto → templates utility aprovados + opt-out honrado. Mas o **default universal é o assistido (`wa.me`)**: o automático é opcional e não trava a operação na verificação Meta. Evolution apenas em dev.
3. **Outbox + Quartz, sem broker** — RabbitMQ/Kafka adiados; Postgres aguenta a volumetria por anos.
4. **PSP padrão = Asaas (REST/API key, self-service) atrás da SPI `PixProvider`** (ADR-4) — Asaas dá autonomia total no onboarding (só API key, sem mTLS/P12); **Efí** é adapter avançado opcional (mTLS/Pix Automático nativo). A SPI já existe (`PixProvider.java`); o adapter Asaas é a 1ª implementação HTTP real — destrava o que dependia do sandbox Efí do fundador.
5. **Monólito modular** — 1 dev; fronteiras de pacote claras.
6. **Lançar sem integrações obrigatórias (canal assistido)** (ADR-6) — wa.me + BR Code estático local tiram Meta e PSP do caminho crítico; o motor de cobrança (o código mais difícil) é 100% compartilhado entre trial, piso e pago. O canal é uma flag, não um fork; conectar Asaas/Meta é opt-in.
