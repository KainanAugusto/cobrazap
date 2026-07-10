# 12 — Plano de Implementação · CobraZap

> Documento **vivo** de execução: divide o desenvolvimento em fases (alinhadas aos sprints do doc 09), registra o que foi implementado e o estado atual. **Toda entrega atualiza este doc e o README.** Desenvolvimento 100% AI-driven (Claude Code); a documentação (docs 01–11) é a fonte de verdade — divergência encontrada durante a implementação → corrigir o doc ou o código, nunca ignorar.

## Princípios de execução

1. **Docs → código**: toda regra implementada cita a RN correspondente (rastreabilidade doc 02).
2. **Definition of Done** (doc 09 §3): código + testes; migration versionada; RN citada; smoke local via Docker; texto de UI em pt-BR.
3. **Docker-first**: o ecossistema inteiro sobe com `docker compose up` desde a Fase 0.
4. **Fase só fecha com critério de saída verificado** — e com o "Registro de implementação" (§ final) atualizado.

## Stack pinada

| Componente | Versão | Racional |
|---|---|---|
| Java | 21 (LTS) | doc 04 |
| Quarkus | **3.20.x (LTS)** | produto financeiro → stream LTS |
| PostgreSQL | 16 | doc 04 |
| Redis | 7 | doc 04 |
| Node | 24.x | frontend (Vite) — no host apenas dev; imagem `node:24-alpine` cristaliza a versão no build |
| React | 18 + Vite 5 + TS + Tailwind | doc 04 |
| Migrations | Flyway | doc 05 |

---

## Fase 0 — Fundação (Sprint 1 · doc 09)

**Escopo:** monorepo (`backend/` + `frontend/` + `docker-compose.yml`); Quarkus com Flyway V1 = schema completo do doc 05; auth JWT + refresh + papéis (RN-060); registro de conta (tenant + owner); health/metrics; base de testes (unit + Testcontainers); frontend com login/registro e shell do painel.

**Critérios de saída:**
- [x] `docker compose up` sobe PG + Redis + backend + frontend (4 containers healthy)
- [x] Registro→login→`GET /me` funcionando de ponta a ponta (via nginx :8081)
- [x] Migration V1 aplica o schema do doc 05 sem erro
- [x] Teste de integração de auth verde (PG dedicado via `scripts/test-db.sh`)

**Status:** ✅ concluída (2026-07-09)

## Fase 1 — Catálogo e importação (Sprint 2 · E2)

**Escopo:** CRUD pagadores/planos/contratos (RN-001..006); validação E.164 e duplicados (US-2.1); importação CSV/XLSX com simulação/confirmação/rollback (US-2.2); pausa/cancelamento de contrato (RN-004/005); telas correspondentes.

**Critérios de saída:** planilha real de teste migrada em <10 min; testes de RN-001..006 verdes; isolamento multi-tenant testado na CI (RN-061).

**Status:** ✅ concluída (2026-07-10) — pendência leve: merge assistido de duplicados (US-2.1) fica para o polish pré-lançamento

## Fase 2 — Motor de cobrança + envio assistido → **LANÇAMENTO FREE** (Sprint 3 · E3 + E0)

**Escopo:** job de geração idempotente (RN-010/011) + `job_run`; estados e `charge_event` (RN-014); multa/juros/pontualidade (RN-012/013) com property tests; baixa manual (RN-015); **BR Code estático local (RN-039)** com property tests; **lista do dia + tarefas wa.me (RN-037/038)**; painel "hoje" simplificado (RN-044); limites do plano Grátis (RN-054); landing + cadastro self-service.

**Critérios de saída:** fluxo completo cadastro→importação→lista do dia→envio 2 cliques→baixa manual; gate de tração definido no doc 09 (S8) armado.

**Status:** ✅ concluída (2026-07-10) — motor, régua assistida, Pix estático, painel "hoje", landing pública, CTAs de upgrade instrumentados e aba Cobranças. **Pendências para o lançamento real (não bloqueiam código):** revisão dos textos default com usuários reais, domínio/deploy em VPS e divulgação (doc 11)

## Fase 3 — PSP Efí: QR dinâmico + conciliação (Sprint 4 · E4 parcial + E6)

**Escopo:** SPI `PixProvider` + `EfiPixProvider` (OAuth mTLS, `cob`); webhooks Efí idempotentes (RN-040); reemissão com valor atualizado (RN-012); recibo; reconciliação diária; credenciais cifradas AES-256-GCM (doc 08 §3).

**Critérios de saída:** sandbox Efí: cobrança→QR→pagamento→baixa+evento ≤60s; replay de webhook não duplica baixa.

**Status:** 🔨 estrutura completa (2026-07-10) — toda a mecânica implementada e testada com mock da SPI: cifra AES-GCM de credenciais, conexão PSP, `QrService` (QR dinâmico assume sobre o estático, reemissão por valor atualizado), webhook `/webhooks/efi/pix` idempotente com `webhook_event` bruto, `PaymentIngestService` (baixa + parada da régua + recibo), reconciliação diária. **Bloqueado em ação do fundador:** criar conta Efí + credenciais sandbox (doc 09 §1) para implementar o HTTP real do `EfiPixProvider` (OAuth mTLS + `/v2/cob`) e homologar

## Fase 4 — Régua WhatsApp automática (Sprint 5 · E5)

**Escopo:** Cloud API (conexão manual assistida); templates do MVP; outbox+sender (RN-031/032); opt-out (RN-033); fila de respostas (RN-034/035); migração de canal `assisted`→`automatic` (RN-038); billing do SaaS mínimo (RN-050..053). **Beta com 5 design partners.**

**Critérios de saída:** régua ponta a ponta em número de teste; teste automatizado da corrida pagamento×envio (RN-031).

**Status:** ⏳ pendente

## Fase 5 — Pix Automático + hardening → GA (Sprint 6 · E4 completo)

**Escopo:** `rec`/`cobr` (RN-020..026); funil de adesões; dashboard mensal (E7); checklist de segurança (doc 08 §7); homologação Efí produção (doc 09 §5); exportações; docs de ajuda.

**Critérios de saída:** roteiro de homologação completo com a conta do fundador; checklist doc 08 §7 100%.

**Status:** ⏳ pendente

---

## Registro de implementação

> Atualizado a cada entrega. Formato: data · fase · o quê (RNs) · evidência.

| Data | Fase | Entrega | RNs / refs |
|---|---|---|---|
| 2026-07-09 | 0 | Monorepo `backend/` (Quarkus 3.20.1 LTS, Java 21) + `frontend/` (Vite+React 18+TS+Tailwind) + `docker-compose.yml` | doc 04 |
| 2026-07-09 | 0 | Flyway `V1__baseline.sql`: schema completo do doc 05 (+ `refresh_token`; doc 05 atualizado — paridade) | doc 05 |
| 2026-07-09 | 0 | Auth: `POST /auth/register` (tenant+owner **no plano Grátis**, canal `assisted`), `/auth/login`, `/auth/refresh` (rotativo, anti-reuso), `GET /me`; senha argon2id; erros RFC 7807 | RN-037, RN-054, RN-060; doc 06 §1, doc 08 §3 |
| 2026-07-09 | 0 | Teste de integração `AuthFlowTest` (6 cenários, inclui anti-reuso de refresh e anti-enumeração) — verde | doc 09 §4 |
| 2026-07-09 | 0 | Frontend: login/registro (pt-BR, CTA "comece grátis") + shell autenticado com badge do canal; proxy dev e nginx | E1 parcial |
| 2026-07-09 | 0 | Scripts: `scripts/test-db.sh` (PG de teste), `scripts/gen-jwt-keys.sh` (chaves JWT do compose) | — |
| 2026-07-09 | 1 | Catálogo: CRUD pagadores (E.164, duplicado 409, soft delete, limite Grátis 402) + planos (limites legais de multa/juros validados) + contratos (criar/pausar/retomar/cancelar/reajustar, com auditoria) | RN-001..006, RN-012 (limites), RN-054, RN-060/061 |
| 2026-07-09 | 1 | Importação CSV **e XLSX** (V2): upload multipart → validação linha a linha → simulação → confirmação (get-or-create de plano) → rollback ≤24h se nada cobrado; limite do Grátis no lote; XLSX convertido pelo `XlsxReader` (POI) para o mesmo pipeline de validação. **Pendente: tela de importação com preview** | US-2.2, doc 07 §4; tabela `import_batch` adicionada ao doc 05 (paridade) |
| 2026-07-09 | 1 | Testes: `CatalogFlowTest` (6 — inclui isolamento multi-tenant RN-061) + `ImportFlowTest` (4) — suíte total 16/16 verde | doc 09 §4 |
| 2026-07-09 | 1 | Frontend: abas Hoje/Pagadores/Planos/Importar — lista+busca+cadastro de pagadores; planos com papéis (staff não cria/importa); **tela de importação** com upload, erros linha a linha, prévia e confirmação | US-2.1/2.2, RN-060 |
| 2026-07-09 | 1 | CI GitHub Actions: testes do backend (PG service container) + build/type-check do frontend | doc 04 §1 |
| 2026-07-10 | 0/1 | Ecossistema Docker validado: 4 containers healthy, smoke registro→login→/me via nginx (:8081); imagens por cópia de artefato (`scripts/build-images.sh`) | doc 04 §5 |
| 2026-07-10 | 2 | Motor de cobrança: `MoneyCalc` (multa 2%, juros pro rata die 1% a.m., pontualidade — property tests jqwik), `ChargeGenerationJob` (idempotente, lease Redis, `job_run`, quota Grátis RN-054, overdue roll), cobrança avulsa, baixa manual com Idempotency-Key + parada da régua, cancelar/write-off, timeline `charge_event` | RN-010..015, RN-031, RN-014 |
| 2026-07-10 | 2 | `StaticBrCode`: BR Code Pix estático EMV local com CRC16 (vetor canônico + property tests); prévia em `/tenant/settings/pix-preview`; validação de formato da chave + auditoria de troca | RN-039, doc 08 §5.3 |
| 2026-07-10 | 2 | Régua assistida: seed de política default + 7 templates pt-BR no registro (RN-030), `DunningMaterializer` (passo do dia → `awaiting_manual`, opt-out pulado, issued na 1ª materialização), `GET /send-tasks` agregado por pagador com wa.me + mark-sent/unmark, `GET /dashboard/today` | RN-030..033, RN-037/038, RN-044 |
| 2026-07-10 | 2 | Frontend: tela "Hoje" real (cards + lista do dia com "Enviar no WhatsApp"/desfazer/baixa em 1 clique + setup guiado da chave Pix); criação de contrato inline em Pagadores | E0 (US-0.1/0.2/0.3), US-2.3 |
| 2026-07-10 | 2 | Teste `FreeFlowTest`: fluxo Grátis completo (geração idempotente → tarefa wa.me com Pix → mark-sent/undo → baixa manual para a régua → painel) — suíte 27 execuções verdes | doc 09 §4 |
| 2026-07-10 | 2 | **Landing pública** (promessa, como funciona, preços do doc 10, CTA "comece grátis"); planos pagos como "em breve" com aviso de early adopter | doc 11 §1/§7 |
| 2026-07-10 | 2 | **CTAs de upgrade instrumentados**: banners por gatilho de uso (volume de tarefas ≥10, conciliação manual) + `POST /track` gravando o funil free→pago em `audit_log`; nunca bloqueiam operação | US-0.4, doc 10 §2 |
| 2026-07-10 | 2 | Aba **Cobranças**: lista com filtro por status, devido hoje (memória de cálculo) e baixa em 1 clique | RN-044, doc 06 §3 |
| 2026-07-10 | 2 | Suíte 28 execuções verdes; stack Docker revalidada (fix: `.dockerignore` com `!target/quarkus-app/**` para o cache detectar artefato novo) | — |
| 2026-07-10 | 3 | `CryptoService` AES-256-GCM (IV aleatório, keyId p/ rotação) + conexão PSP: `POST /connections/psp` guarda credenciais cifradas e valida via SPI; teste prova que segredo nunca fica em claro no banco | doc 08 §3, doc 07 §1.1, RN-060 |
| 2026-07-10 | 3 | SPI `PixProvider` (healthCheck, createDynamicQr, fetchDocStatus, registerWebhook) + `EfiPixProvider` esqueleto (HTTP real aguarda sandbox) + mock nos testes | doc 07 §1.2, ADR-4, doc 09 §4 |
| 2026-07-10 | 3 | `QrService`: com PSP ativo o QR dinâmico assume a tarefa assistida e é reemitido quando o valor do dia muda; `active_pix` no detalhe da cobrança | RN-039, RN-012, US-4.1, doc 06 §3 |
| 2026-07-10 | 3 | Webhook `/webhooks/efi/pix`: grava bruto sempre (`webhook_event`), dedupe por e2eid, nunca 500; `PaymentIngestService` liquida idempotente, para a régua e agenda recibo (tarefa assistida no Grátis); `ReconciliationJob` diário (±5 dias) | RN-040, RN-031, RN-043, doc 06 §7 |
| 2026-07-10 | 3 | Testes: `PspConnectionFlowTest` (4) + `WebhookFlowTest` (5 — QR dinâmico assume, liquidação, replay, txid desconhecido) — suíte 37 execuções verdes | doc 09 §4 |
