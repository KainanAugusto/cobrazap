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
- [ ] `docker compose up` sobe PG + Redis + backend + frontend
- [ ] Registro→login→`GET /me` funcionando de ponta a ponta (via frontend)
- [ ] Migration V1 aplica o schema do doc 05 sem erro
- [ ] Teste de integração de auth verde (Testcontainers)

**Status:** 🔨 em andamento

## Fase 1 — Catálogo e importação (Sprint 2 · E2)

**Escopo:** CRUD pagadores/planos/contratos (RN-001..006); validação E.164 e duplicados (US-2.1); importação CSV/XLSX com simulação/confirmação/rollback (US-2.2); pausa/cancelamento de contrato (RN-004/005); telas correspondentes.

**Critérios de saída:** planilha real de teste migrada em <10 min; testes de RN-001..006 verdes; isolamento multi-tenant testado na CI (RN-061).

**Status:** ⏳ pendente

## Fase 2 — Motor de cobrança + envio assistido → **LANÇAMENTO FREE** (Sprint 3 · E3 + E0)

**Escopo:** job de geração idempotente (RN-010/011) + `job_run`; estados e `charge_event` (RN-014); multa/juros/pontualidade (RN-012/013) com property tests; baixa manual (RN-015); **BR Code estático local (RN-039)** com property tests; **lista do dia + tarefas wa.me (RN-037/038)**; painel "hoje" simplificado (RN-044); limites do plano Grátis (RN-054); landing + cadastro self-service.

**Critérios de saída:** fluxo completo cadastro→importação→lista do dia→envio 2 cliques→baixa manual; gate de tração definido no doc 09 (S8) armado.

**Status:** ⏳ pendente

## Fase 3 — PSP Efí: QR dinâmico + conciliação (Sprint 4 · E4 parcial + E6)

**Escopo:** SPI `PixProvider` + `EfiPixProvider` (OAuth mTLS, `cob`); webhooks Efí idempotentes (RN-040); reemissão com valor atualizado (RN-012); recibo; reconciliação diária; credenciais cifradas AES-256-GCM (doc 08 §3).

**Critérios de saída:** sandbox Efí: cobrança→QR→pagamento→baixa+evento ≤60s; replay de webhook não duplica baixa.

**Status:** ⏳ pendente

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
| 2026-07-09 | 1 | Importação CSV (V2): upload multipart → validação linha a linha → simulação → confirmação (get-or-create de plano) → rollback ≤24h se nada cobrado; limite do Grátis no lote. **Pendente: XLSX (Apache POI) e tela de importação** | US-2.2, doc 07 §4; tabela `import_batch` adicionada ao doc 05 (paridade) |
| 2026-07-09 | 1 | Testes: `CatalogFlowTest` (6 — inclui isolamento multi-tenant RN-061) + `ImportFlowTest` (4) — suíte total 16/16 verde | doc 09 §4 |
| 2026-07-09 | 1 | Frontend: abas Hoje/Pagadores/Planos — lista+busca+cadastro de pagadores, planos com papéis (staff não cria) | US-2.1, RN-060 |
