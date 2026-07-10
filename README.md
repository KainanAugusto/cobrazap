# CobraZap

> **Sua mensalidade cai na conta sozinha. E quem atrasa, o CobraZap cobra por você — educadamente, no WhatsApp.**

SaaS de cobrança recorrente para negócios de mensalidade (academias, escolinhas, cursos, clínicas, studios): adesão ao **Pix Automático** (débito automático via Pix, sem taxa de cartão), fallback com QR Pix dinâmico, e **régua de cobrança automática no WhatsApp** — lembrete antes, cobrança no dia, insistência educada depois, recibo na hora do pagamento.

**Começa grátis, sem conectar nada**: o plano Grátis gera a lista do dia com as mensagens de cobrança prontas (nome, valor atualizado, Pix copia-e-cola) — a secretária envia cada uma em **2 cliques** pelo próprio WhatsApp (link `wa.me`). O upgrade para os planos pagos liga o envio automático (Cloud API), o QR dinâmico com baixa automática e o Pix Automático — mesma régua, mesmo motor, só troca o canal (docs 02 RN-037..039/054 e 03 E0).

**Produto 100% standalone**: o CobraZap é o sistema de cobrança do cliente (cadastro de alunos/contratos próprio, importação por planilha). Únicas dependências (apenas nos planos pagos): APIs de funcionalidade — PSP Pix (Efí/Asaas) e WhatsApp.

## Por que este produto

- **Inadimplência é a dor nº 1 do negócio de mensalidade** — 15–30% de atraso é comum em academias e escolinhas; cobrar manualmente constrange e consome horas.
- **Pix Automático mudou o jogo (2025/26)**: recorrência com débito automático sem convênio bancário e sem os 3–6% do cartão. Processadoras reportam crescimento de ~180% ao trimestre. A categoria "cobrança recorrente Pix-first" está sendo criada AGORA.
- **Régua no WhatsApp funciona**: casos de mercado mostram reduções de mais de 50% na inadimplência com cobrança automatizada via WhatsApp + Pix.
- Concorrentes (Asaas, Cora, Vindi) são plataformas financeiras genéricas que cobram por transação; sistemas verticais (de academia etc.) são caros e forçam troca de sistema. O CobraZap é a **camada de cobrança simples, com preço fixo**, para quem só quer receber em dia.

## Números-alvo (12 meses pós-lançamento)

| Métrica | Meta |
|---|---|
| Clientes pagantes | 100 |
| MRR | R$ 18.000+ |
| Redução média de inadimplência dos clientes | ≥ 40% |
| Churn mensal | < 3% |
| Adesão Pix Automático (pagadores dos clientes) | ≥ 35% da base ativa |

## Documentação

| Doc | Conteúdo |
|---|---|
| [01 — Visão e estratégia](docs/01-visao-e-estrategia.md) | Problema, ICP, proposta de valor, estratégia free-first (§2.1), concorrência, KPIs, riscos |
| [02 — Regras de negócio](docs/02-regras-de-negocio.md) | RN-xxx: contratos, geração de cobrança, Pix Automático, régua, canal assistido (D.1), conciliação |
| [03 — Funcionalidades e MVP](docs/03-funcionalidades-e-mvp.md) | Épicos, user stories, critérios de aceite, corte Free (MVP-0)/MVP pago/v1.1/v2 |
| [04 — Arquitetura e stack](docs/04-arquitetura-e-stack.md) | Componentes, motor de cobrança, fluxos, infra, custos |
| [05 — Banco de dados](docs/05-banco-de-dados.md) | DDL PostgreSQL completo |
| [06 — API](docs/06-api.md) | REST, webhooks (PSP/Meta), payloads |
| [07 — Integrações](docs/07-integracoes.md) | Efí/Asaas (Pix Automático), WhatsApp (Cloud API/Evolution), e-mail |
| [08 — Segurança e LGPD](docs/08-seguranca-e-lgpd.md) | Papéis LGPD, criptografia, webhooks assinados, retenção |
| [09 — Plano de desenvolvimento](docs/09-plano-de-desenvolvimento.md) | Free no ar na semana 6, GA pago na 12, gates, testes, homologação PSP, DoD |
| [10 — Precificação](docs/10-precificacao.md) | Plano Grátis (PLG) + pagos, unit economics, metas |
| [11 — Go-to-market](docs/11-go-to-market.md) | PLG (canal nº 0), parcerias com contadores, playbook, beta |

| [12 — Plano de implementação](docs/12-plano-de-implementacao.md) | Fases de execução, status atual e registro do que foi implementado |

## Stack em uma linha

Quarkus 3.20 LTS (Java 21) + PostgreSQL 16 + Redis 7 + Efí/Asaas (Pix) + WhatsApp Cloud API + React 18 — deploy em VPS com Docker Compose.

## Como rodar

**Ecossistema completo (Docker):**
```bash
./scripts/gen-jwt-keys.sh        # uma vez: chaves de assinatura JWT (docker/secrets, fora do git)
docker compose up --build        # PG 16 + Redis 7 + backend + frontend
# → painel em http://localhost:8081
```

**Desenvolvimento:**
```bash
# backend (usa Dev Services, ou ./scripts/test-db.sh up se o Testcontainers não vir o Docker)
cd backend && ./mvnw quarkus:dev        # API em :8080

# frontend
cd frontend && npm install && npm run dev   # painel em :5173 (proxy /api → :8080)

# testes do backend
./scripts/test-db.sh up && cd backend && ./mvnw test
```

## Estado da implementação

Fase atual: **Fase 2 — núcleo do plano Grátis pronto** (ver [docs/12](docs/12-plano-de-implementacao.md)).

| Área | Status |
|---|---|
| Monorepo + Docker Compose (4 containers) + CI | ✅ |
| Schema completo (Flyway V1+V2, doc 05) | ✅ |
| Auth: registro no plano Grátis, login, refresh rotativo, `/me` (RN-054/060) | ✅ |
| Catálogo: pagadores/planos/contratos (RN-001..006, RN-061) | ✅ |
| Importação CSV/XLSX com simulação→confirmação→rollback 24h (US-2.2) | ✅ |
| Motor de cobrança: geração idempotente, multa/juros, avulsa, baixa manual (RN-010..015) | ✅ |
| Pix BR Code estático local com prévia de conferência (RN-039) | ✅ |
| Régua assistida: lista do dia + wa.me + parada por pagamento (RN-030/031/037/038) | ✅ |
| Painel "hoje" + telas Pagadores/Planos/Importar (RN-044) | ✅ |
| Landing pública + CTAs de upgrade instrumentados (US-0.4) + aba Cobranças | ✅ |
| PSP: conexão cifrada, QR dinâmico via SPI, webhook idempotente, reconciliação (RN-040) | 🔨 estrutura pronta — falta adapter HTTP Efí (requer sandbox do fundador) |
| Régua automática (Cloud API) e Pix Automático | Fases 4–5 |
