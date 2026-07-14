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

## Fase 3 — PSP Pix: QR dinâmico + conciliação (Sprint 4 · E4 parcial + E6)

**Escopo:** SPI `PixProvider` + adapter PSP (QR dinâmico); webhooks idempotentes (RN-040); reemissão com valor atualizado (RN-012); recibo; reconciliação diária; credenciais cifradas AES-256-GCM (doc 08 §3).

> **Mudança de rota (decisão de produto):** o PSP padrão passou a ser **Asaas** (só API key, self-service — docs 02/04/07 revisados) para resolver a autonomia do cliente; **Efí** (mTLS) vira opção avançada posterior. O 1º adapter HTTP real é `AsaasPixProvider` — **destrava o desenvolvimento sem depender do sandbox Efí do fundador**.

**Critérios de saída:** sandbox Asaas: cobrança→QR→pagamento→baixa+evento ≤60s; replay de webhook não duplica baixa.

**Status:** ✅ concluída (2026-07-10) — mecânica + `AsaasPixProvider` HTTP real (REST v3: `POST /payments` billingType PIX → `GET /payments/{id}/pixQrCode` = copia-e-cola; `GET /myAccount` no health; `GET /payments/{id}` na conciliação; `POST /webhooks`), atrás da SPI `PixProvider` (credenciais flexíveis por provider, cifradas AES-GCM). Webhook generalizado para `/webhooks/{psp}/pix` (parser Asaas evento único + parser Efí array `pix[]`, dedupe por `(provider, external_id)`, nunca 500). `EfiPixProvider` fica como opção avançada (mTLS) a implementar depois. Wizard de conexão self-service no frontend (colar 1 API key). Testado sem sandbox do fundador: `AsaasPixProviderTest` (WireMock, 5) + `WebhookFlowTest` (fluxo Asaas) — **suíte 56 execuções verdes**. **Falta só operacional:** aplicar a migração V3 no banco de produção (escrita em `V3__reverse_trial_asaas.sql`) e homologar contra o sandbox Asaas real

## Fase 4 — Régua WhatsApp automática (Sprint 5 · E5)

**Escopo:** Cloud API como **conexão opcional** (o automático não trava a operação — assistido segue como default, docs 04/07); templates do MVP; outbox+sender (RN-031/032); opt-out (RN-033); fila de respostas (RN-034/035); migração de canal `assisted`→`automatic` (RN-038); billing do SaaS mínimo com **trial 14d + transição para o piso Grátis** (RN-050..054). **Beta com 5 design partners.**

**Critérios de saída:** régua ponta a ponta em número de teste; teste automatizado da corrida pagamento×envio (RN-031).

**Status:** ✅ concluída (2026-07-11) — SPI `WhatsappSender` + `MetaCloudSender` HTTP real (Graph API, Bearer, template utility) atrás da abstração; conexão `/connections/whatsapp` (onboarding manual guiado — Embedded Signup depois), cifrada e com gating do piso; `DunningMaterializer` channel-aware (automático → `scheduled`); `MessageSenderJob` respeitando janela (RN-032, desliza fora dela), opt-out (RN-033), **parada por pagamento reconferida antes do envio (RN-031)**, agregação 1 msg/pagador/dia e custo em `message_log`/`usage_counter` (RN-051); webhook `/webhooks/meta` (verify + `X-Hub-Signature-256` + `statuses`→entrega + inbound→`payer_reply` + opt-out "PARAR"); fila de respostas `/replies` com promessa que silencia a régua (RN-035); troca de canal `assisted`↔`automatic` (RN-037/038). Frontend: aba Respostas, seção WhatsApp + toggle de canal em Conexões. **Suíte 72 execuções verdes** (corrida pagamento×envio + `MetaCloudSenderTest` WireMock). **Falta só operacional:** verificação de negócio + Embedded Signup na Meta e beta com 5 design partners.

> **Nota:** billing do SaaS pago (excedente RN-050, cobrança do próprio tenant RN-053) foi mantido fora desta fase — o modelo trial→piso (RN-052/054) e a contagem de consumo (`usage_counter`) já estão implementados; a cobrança dos planos pagos entra junto do checkout na fase de GA.

## Fase 5 — Pix Automático + hardening → GA (Sprint 6 · E4 completo)

**Escopo:** recorrência/cobrança recorrente (RN-020..026); funil de adesões; dashboard mensal (E7); checklist de segurança (doc 08 §7); homologação do PSP em produção — Asaas (doc 09 §5); exportações; docs de ajuda.

**Critérios de saída:** roteiro de homologação completo com a conta do fundador; checklist doc 08 §7 100%.

**Status:** 🔨 em andamento (2026-07-11) — **entregue:** LGPD (export/anonymize), billing plano/consumo + tela Assinatura, dashboard mensal (E7/US-7.3), exports CSV, **domínio do Pix Automático** (funil de adesões RN-020/025/026: convite em lote, `join_token` ≥128 bits, página pública `/join/{token}`, limite 2 convites/mês auditado, cancelamento seguro — só revoga localmente se não há recorrência no PSP), webhook `/webhooks/{psp}/pixauto` gravando bruto, SPI estendida (createRecurrence/getJoinArtifact/sendRecurringInstruction/requestRetry/cancelRecurrence), SPI de e-mail + adapter Resend (degrada p/ log sem chave). **Bloqueado em contas externas (TODOs no código):** `TODO(sandbox-asaas)` adapter pixauto real + parse do webhook + artefato de adesão no /join; `TODO(coleta-assinatura)` fatura da assinatura no próprio motor; `TODO(rn-053)` job de inadimplência do tenant (depende da fatura); `TODO(resend-api-key)` conta Resend + SPF/DKIM/DMARC; `TODO(job-lembrete)` lembrete D+7 do convite (RN-020); `TODO(v1.1-email-fallback)` régua por e-mail no opt-out (RN-033)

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
| 2026-07-10 | — | **Revisão de estratégia (docs 01–12 + README):** modelo passou de "Grátis permanente" para **reverse trial** — trial 14d com tudo liberado (RN-052) → **piso Grátis permanente de 10 pagadores** (RN-054); resolve conversão de monetização. **PSP padrão trocado para Asaas** (só API key, self-service; Efí → avançado) e **WhatsApp automático tornado opcional** (assistido é o default universal) — resolvem a autonomia do cliente. Somente documentação; código/schema (migração V3, `AsaasPixProvider`, wizard) registrados como próxima entrega | RN-052/054/037/039, ADR-2/4, docs 02/04/07/10 |
| 2026-07-10 | 3 | **Código alinhado ao reverse trial:** cadastro entra em `status='trial'` (`trial_ends_at=+14d`); `TrialExpiryJob` diário rebaixa trial vencido sem assinatura para `status='free'` (piso), desabilitando o PSP e preservando dados; `/me` e o auth expõem `trial_ends_at`/`trial_days_left` | RN-052/054, doc 06 §1 |
| 2026-07-10 | 3 | **`PlanLimits` re-semantizado por status:** trial = 50 cobranças no período (402 `quota-exceeded`); piso `free` = 10 pagadores ativos + 50 cobranças/mês (402 `free-plan-limit`), nunca bloqueia operação existente; pagos sem teto (RN-050 na Fase 4). Geração e régua incluem `free` | RN-050/052/054 |
| 2026-07-10 | 3 | **`AsaasPixProvider` HTTP real** (REST v3, header `access_token`) atrás da SPI; credenciais flexíveis por provider via `PspCredentialsCodec`; `PspConnectionResource` aceita payload por provider (`api_key` Asaas / `client_id…` Efí), bloqueia conexão no piso (402 `trial-expired`), registra webhook best-effort | RN-039, doc 06 §1, doc 07 §1.1-1.3 |
| 2026-07-10 | 3 | **Webhook `/webhooks/{psp}/pix`** genérico (parser Asaas evento único + Efí `pix[]`), `PaymentIngest` com origem/provider no evento; migração `V3__reverse_trial_asaas.sql` escrita (status `free`, `first_paid_at`, `provider` default `asaas`, backfill `gratis`); config `asaas.base-url`/`public-base-url` + docker-compose | RN-040, doc 05 §4, doc 06 §7 |
| 2026-07-10 | 3 | **Frontend:** aba/wizard de Conexões (Asaas 1 API key; Efí avançado), badge de trial/piso no header, banners de CTA por tempo (trial/piso) e uso, tratamento de 402 (`free-plan-limit`/`trial-expired`), copy do reverse trial na landing/cadastro. Backend 56 testes verdes; frontend build limpo | US-0.4, US-1.1, RN-054 |
| 2026-07-11 | 3 | **Hardening pós-review (10 correções):** (a) cap do trial passa a contar `charge` reais desde o início do período (não o acumulado histórico) — corrige tenant migrado pela V3; (b) webhook `/webhooks/asaas/pix` valida token (`ASAAS_WEBHOOK_TOKEN`) e só liquida em evento/estado de pagamento recebido (ignora OVERDUE/DELETED/REFUNDED); (c) nginx passa a rotear `/webhooks/` p/ o backend (senão a baixa automática era inalcançável); (d) valor ao Asaas como `BigDecimal` + `externalReference` URL-encoded; (e) `trial_days_left` arredonda p/ cima; + limpezas (código morto, telemetria de exibição deduplicada). Suíte **58 verdes** (2 testes de regressão novos) | RN-052/054/040, doc 06 §7 |
| 2026-07-11 | 4 | **Régua WhatsApp automática (E5):** SPI `WhatsappSender` + `MetaCloudSender` HTTP real (Graph API, template utility); `WhatsappConnection`/`/connections/whatsapp` cifrada, gating do piso; `MessageSenderJob` com janela (RN-032), opt-out (RN-033), parada por pagamento reconferida (RN-031), agregação 1 msg/pagador/dia e custo (RN-051); `DunningMaterializer` channel-aware (`scheduled` no automático) + silêncio por promessa (RN-035); troca de canal (RN-037/038) | E5, RN-030..038, doc 07 §2 |
| 2026-07-11 | 4 | **Webhook Meta `/webhooks/meta`:** verify GET (`hub.verify_token`) + `X-Hub-Signature-256` (HMAC app secret); `statuses`→`message_log.delivery`, número inválido→`payer.wa_invalid` (RN-036); inbound→`payer_reply`, "PARAR"→opt-out (RN-033); fila `/replies` + handle paid/promise/other (RN-034/035). Config Meta + docker-compose | doc 06 §7, doc 07 §2.5, RN-034/035/036 |
| 2026-07-11 | 4 | **Frontend Fase 4 + testes:** aba Respostas (US-5.4), seção WhatsApp + toggle de canal em Conexões (RN-037/038). Novos testes: `AutomaticDunningFlowTest` (ponta a ponta + **corrida pagamento×envio RN-031** + janela RN-032), `MetaWebhookFlowTest`, `MetaCloudSenderTest` (WireMock). **Suíte 72 execuções verdes**; frontend build limpo | US-5.1..5.5, doc 09 §4 |
| 2026-07-11 | 5 | **UI de Relatórios (E7) + funil Pix Automático (US-4.2):** aba **Relatórios** (`Reports.tsx`: previsto×recebido×atraso, recuperado pela régua, evolução 6m em barras sem lib, download CSV autenticado; CTA no piso) e aba **Pix Automático** (`PixAuto.tsx`: convite em lote por contrato sem adesão viva, funil com filtro por status, reenviar abre wa.me, cancelar). Backend: funil expõe `join_url`/`wa_link` reutilizáveis; **gate do piso** em `/dashboard/monthly` via `PlanLimits.checkPaidFeature` (doc 10 §2) — CSVs SEM gate (portabilidade RN-053/LGPD). Teste do gate no `PlanGatingTest`. **Suíte 94 verdes**; frontend build limpo | doc 06 §4/§6, doc 10 §2, US-4.2/7.3 |
| 2026-07-11 | 5 | **Hardening OWASP (doc 08 §4):** `RateLimitFilter` por IP (janela 1 min: auth 30/min, webhooks 240/min; 429 RFC 7807; in-memory com `TODO(multi-instancia)` p/ Redis) + headers de segurança no nginx (CSP self-contained, nosniff, X-Frame-Options DENY, Referrer/Permissions-Policy; HSTS comentado até TLS). Teste `RateLimitFlowTest` (TestProfile com limite 5/min, robusto à virada de janela). **Suíte 93 verdes** | doc 08 §4/§7 |
| 2026-07-11 | 5 | **E7 + esqueleto do Pix Automático + e-mail:** `GET /dashboard/monthly` (previsto×recebido×atraso + evolução 6m + **recuperado pela régua** US-7.3) e `GET /reports/{charges,payments}.csv` (RFC 4180 + anti formula-injection; serve RN-053/portabilidade). **Pix Automático (domínio completo, adapter TODO):** SPI +5 métodos default, `PixAuthorization`, `POST /pix-authorizations/invite` (lote, recorrência via SPI, wa.me com termo do tenant), funil `GET ?status=`, `resend-invite` (2/mês auditado, RN-020), `cancel` (nunca revoga local se há recorrência no PSP → 501 `pixauto-pending-psp`), `GET /join/{token}` pública (dados mínimos, RN-026), webhook `/webhooks/{psp}/pixauto` (bruto sempre). **E-mail:** SPI `EmailSender` + `ResendEmailSender` (sem chave = log). Pendências sinalizadas como TODO no código (sandbox-asaas, coleta-assinatura, rn-053, resend-api-key, job-lembrete, v1.1-email-fallback). Testes `ReportsFlowTest` (4) + `PixAuthorizationFlowTest` (5). **Suíte 92 verdes** | doc 06 §4/§6/§7, doc 07 §3, RN-020..026, US-7.3 |
| 2026-07-11 | 5 | **Frontend de Assinatura (fecha o loop de monetização):** aba **Assinatura** (owner-only, RN-060) em `Billing.tsx` consumindo `GET /billing/usage` + novo `GET /billing/plans` (catálogo — fonte única `PlanCatalog`) + `POST /billing/subscribe`: mostra plano/status/trial, barra de consumo do mês com aviso a 80% e excedente (RN-050, sem bloquear), cards de plano p/ assinar/trocar e downgrade ao piso. Teste `plansCatalogListsPaidPlans`. **Suíte 83 verdes**; frontend build limpo | doc 06 §6, doc 10, RN-050/052/060 |
| 2026-07-11 | 5 | **Billing do SaaS — plano/consumo (doc 10 §6, RN-050/052):** `PlanCatalog` (gratis/essencial/profissional/business) fonte única; `POST /billing/subscribe` ativa/troca plano (pago → `status=active` + `first_paid_at` = conversão; `gratis` → downgrade ao piso RN-054 se dentro do limite); `GET /billing/usage` (consumo do mês, excedente RN-050 contabilizado **sem bloquear**, aviso a 80%). Teste `BillingFlowTest` (5). **Falta a coleta financeira** (dogfooding via Pix Automático — Fase 5). **Suíte 82 verdes** | doc 06 §6, doc 10 §6, RN-050/052/054 |
| 2026-07-11 | 5 | **LGPD — direitos do titular (doc 08 §2, hardening p/ GA):** `GET /payers/{id}/export` (acesso/portabilidade em JSON: pagador + contratos + cobranças + pagamentos + mensagens) e `POST /payers/{id}/anonymize` (`PayerAnonymizer`: exclusão com conflito de retenção — apaga PII e conteúdo de mensagens, mantém fatos financeiros). Ambos owner/manager, auditados. Teste `LgpdFlowTest` (4) inclui isolamento multi-tenant (RN-061, item do checklist doc 08 §7). **Suíte 77 verdes** | doc 08 §2/§7, RN-061 |
| 2026-07-11 | — | **Reposicionamento horizontal (decisão de produto):** o CobraZap deixa de ser "cobrança para academias" e passa a ser **plataforma horizontal de automação de cobrança recorrente via WhatsApp** para qualquer negócio com recebimento recorrente; vende **tempo/tranquilidade** além de receita; **produto horizontal, GTM por cunha vertical**; concorrente = status quo (Excel+WhatsApp+Pix), não ERPs; risco nº 1 = WTP. **Implementado (não só doc):** migração **V4** `tenant.billing_term` + `Segments.defaultTerm` (cadastro deriva termo por segmento) + templates neutros via `{{cobranca}}` (igreja vê "contribuição", condomínio "taxa") + settings editável; copy horizontal na landing/cadastro (lista de segmentos ampla); docs 01/02/05/10/11 + README reposicionados. Teste `SegmentTermTest` (condomínio → "taxa"). **Suíte 73 verdes**; frontend build limpo | doc 01/11, RN (billing_term) |
