# 05 — Banco de Dados · CobraZap

> PostgreSQL 16, migrations Flyway. Convenções: PK `uuid` (`gen_random_uuid()`), timestamps `timestamptz` (UTC), dinheiro `numeric(12,2)`, enums como `CHECK`, `tenant_id NOT NULL` em toda tabela de domínio.

## 1. Visão do modelo

```
tenant ─┬─ app_user ─── refresh_token
        ├─ psp_connection / whatsapp_connection
        ├─ import_batch (lotes de importação, rollback 24h)
        ├─ payer ─── pix_authorization
        ├─ plan ─── contract (payer×plan) ─── charge ─┬─ charge_event
        │                                             ├─ pix_document (QRs/instruções)
        │                                             ├─ payment
        │                                             └─ message_outbox → message_log
        ├─ dunning_policy ─── dunning_step
        ├─ message_template
        ├─ payer_reply (fila de respostas)
        ├─ usage_counter / tenant_subscription
        └─ webhook_event (bruto) · job_run · audit_log
regulatory_params · holiday (globais)
```

## 2. DDL completo

```sql
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS citext;

-- ============================================================
-- TENANCY
-- ============================================================
CREATE TABLE tenant (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name          text NOT NULL,                       -- nome fantasia (aparece nas mensagens)
  legal_name    text,
  document      text,                                -- CNPJ/CPF (dígitos)
  segment       text,                                -- vertical do tenant (dirige onboarding/termo); produto é horizontal
  billing_term  text NOT NULL DEFAULT 'mensalidade',  -- termo da cobrança ({{cobranca}}): mensalidade/contribuição/taxa/parcela (V4)
  timezone      text NOT NULL DEFAULT 'America/Sao_Paulo',
  status        text NOT NULL DEFAULT 'trial'         -- 'trial' até expirar; 'free' = piso Grátis pós-trial (RN-054)
                CHECK (status IN ('trial','free','active','past_due','blocked','suspended','churned')),
  send_channel  text NOT NULL DEFAULT 'assisted'
                CHECK (send_channel IN ('assisted','automatic')),  -- RN-037 (canal de envio da régua; automatic é opt-in)
  pix_static_key text,                               -- chave Pix p/ BR Code estático (RN-039, trial/piso Grátis)
  settings      jsonb NOT NULL DEFAULT '{}',         -- janela de envio, tom, multa/juros default, lead_days
  onboarding    jsonb NOT NULL DEFAULT '{}',         -- progresso do wizard
  trial_ends_at timestamptz,                         -- RN-052: preenchido no cadastro = now() + 14 dias
  first_paid_at timestamptz,                         -- 1ª assinatura paga (conversão trial→pago; NULL enquanto trial/piso)
  created_at    timestamptz NOT NULL DEFAULT now(),
  updated_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE app_user (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  name          text NOT NULL,
  email         citext NOT NULL,
  phone_e164    text,
  password_hash text,                                -- argon2id
  role          text NOT NULL DEFAULT 'staff' CHECK (role IN ('owner','manager','staff')),  -- RN-060
  is_active     boolean NOT NULL DEFAULT true,
  created_at    timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, email)
);
CREATE INDEX ix_appuser_email ON app_user (email);    -- login é por e-mail global (único no registro)

CREATE TABLE refresh_token (                          -- refresh rotativo (doc 06): só o hash é armazenado
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id       uuid NOT NULL REFERENCES app_user(id),
  token_hash    text NOT NULL UNIQUE,                 -- sha-256 do token opaco
  expires_at    timestamptz NOT NULL,
  revoked_at    timestamptz,
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_refresh_user ON refresh_token (user_id);

-- ============================================================
-- CONEXÕES (PSP / WHATSAPP)
-- ============================================================
CREATE TABLE psp_connection (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id       uuid NOT NULL REFERENCES tenant(id),
  provider        text NOT NULL DEFAULT 'asaas' CHECK (provider IN ('asaas','efi')),  -- Asaas = padrão self-service (API key); Efí = avançado (mTLS)
  credentials_enc bytea NOT NULL,                    -- Asaas: apenas api_key; Efí: client_id/secret + cert mTLS (AES-256-GCM). Blob JSON flexível por provider
  cred_key_id     text NOT NULL,
  pix_key         text,                              -- chave Pix recebedora do tenant
  status          text NOT NULL DEFAULT 'pending'
                  CHECK (status IN ('pending','ok','error','disabled')),
  last_check_at   timestamptz,
  last_error      text,
  created_at      timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, provider)
);

CREATE TABLE whatsapp_connection (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id       uuid NOT NULL REFERENCES tenant(id),
  provider        text NOT NULL DEFAULT 'meta_cloud' CHECK (provider IN ('meta_cloud','evolution')),
  phone_e164      text,
  waba_id         text,                              -- WhatsApp Business Account id
  phone_number_id text,                              -- id do número na Cloud API
  credentials_enc bytea,
  cred_key_id     text,
  quality_rating  text,                              -- GREEN/YELLOW/RED (monitoramento de saúde)
  status          text NOT NULL DEFAULT 'pending'
                  CHECK (status IN ('pending','connected','restricted','banned','error')),
  created_at      timestamptz NOT NULL DEFAULT now()
);

-- ============================================================
-- IMPORTAÇÃO DE PLANILHA (US-2.2: simulação → confirmação → rollback 24h)
-- ============================================================
CREATE TABLE import_batch (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  filename      text,
  status        text NOT NULL DEFAULT 'simulated'
                CHECK (status IN ('simulated','confirmed','rolled_back','expired')),
  total_rows    int NOT NULL DEFAULT 0,
  valid_rows    int NOT NULL DEFAULT 0,
  error_report  jsonb NOT NULL DEFAULT '[]',          -- erros linha a linha
  simulation    jsonb NOT NULL DEFAULT '{}',          -- linhas válidas + resumo ("X pagadores, Y contratos")
  created_by    uuid REFERENCES app_user(id),
  created_at    timestamptz NOT NULL DEFAULT now(),
  confirmed_at  timestamptz,
  rolled_back_at timestamptz
);
-- payer.import_batch_id / contract.import_batch_id marcam o lote (rollback desfaz o lote inteiro)

-- ============================================================
-- PAGADORES, PLANOS, CONTRATOS
-- ============================================================
CREATE TABLE payer (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  name          text NOT NULL,
  phone_e164    text NOT NULL,
  email         citext,
  document      text,                                -- CPF (opcional)
  notes         text,
  tags          text[] NOT NULL DEFAULT '{}',
  wa_opt_out    boolean NOT NULL DEFAULT false,      -- RN-033
  wa_opt_out_at timestamptz,
  wa_invalid    boolean NOT NULL DEFAULT false,      -- RN-036 (número sem WhatsApp)
  credit_balance numeric(12,2) NOT NULL DEFAULT 0,   -- RN-041 (pagamento a maior)
  import_batch_id uuid REFERENCES import_batch(id),  -- US-2.2 (rollback do lote)
  created_at    timestamptz NOT NULL DEFAULT now(),
  deleted_at    timestamptz,
  UNIQUE (tenant_id, phone_e164)
);

CREATE TABLE plan (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  name          text NOT NULL,
  amount        numeric(12,2) NOT NULL CHECK (amount > 0),
  periodicity   text NOT NULL DEFAULT 'monthly' CHECK (periodicity IN ('monthly')),  -- v1.1: weekly, quarterly...
  fine_pct      numeric(5,2),                        -- null = usa default do tenant (limite 2.00) RN-012
  interest_pct_month numeric(5,2),                   -- limite 1.00
  punctuality_discount numeric(12,2),                -- RN-013 (R$ até D0)
  is_active     boolean NOT NULL DEFAULT true,
  created_at    timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, name)
);

CREATE TABLE contract (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  payer_id      uuid NOT NULL REFERENCES payer(id),
  plan_id       uuid NOT NULL REFERENCES plan(id),
  amount        numeric(12,2) NOT NULL,              -- valor efetivo (pode diferir do plano) RN-002
  due_day       smallint NOT NULL CHECK (due_day BETWEEN 1 AND 28),
  start_date    date NOT NULL,
  billing_mode  text NOT NULL DEFAULT 'manual' CHECK (billing_mode IN ('auto','manual')),  -- RN-002
  status        text NOT NULL DEFAULT 'active'
                CHECK (status IN ('active','paused','canceled')),
  paused_at     timestamptz,
  canceled_at   timestamptz,
  cancel_reason text,
  import_batch_id uuid REFERENCES import_batch(id),  -- US-2.2 (rollback do lote)
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_contract_gen ON contract (tenant_id, status, due_day);

-- ============================================================
-- PIX AUTOMÁTICO (AUTORIZAÇÕES)
-- ============================================================
CREATE TABLE pix_authorization (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id       uuid NOT NULL REFERENCES tenant(id),
  payer_id        uuid NOT NULL REFERENCES payer(id),
  contract_id     uuid NOT NULL REFERENCES contract(id),
  psp_rec_id      text,                              -- id da recorrência no PSP (idRec)
  join_token      text NOT NULL UNIQUE,              -- token do link de adesão (RN-026)
  amount          numeric(12,2) NOT NULL,            -- valor fixo (RN-025)
  status          text NOT NULL DEFAULT 'invited'
                  CHECK (status IN ('invited','pending','active','rejected','revoked','expired','error')),
  invited_at      timestamptz NOT NULL DEFAULT now(),
  activated_at    timestamptz,
  revoked_at      timestamptz,
  retry_enabled   boolean NOT NULL DEFAULT true,     -- RN-023
  raw_psp_payload jsonb
);
-- No máximo 1 autorização "viva" por contrato (histórico de revogadas/expiradas é livre)
CREATE UNIQUE INDEX ux_pixauth_alive ON pix_authorization (contract_id)
  WHERE status IN ('invited','pending','active');
CREATE INDEX ix_pixauth_active ON pix_authorization (tenant_id, status);

-- ============================================================
-- COBRANÇAS
-- ============================================================
CREATE TABLE charge (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id       uuid NOT NULL REFERENCES tenant(id),
  contract_id     uuid REFERENCES contract(id),      -- null se avulsa
  payer_id        uuid NOT NULL REFERENCES payer(id),
  kind            text NOT NULL DEFAULT 'recurring' CHECK (kind IN ('recurring','oneoff')),
  competence      date,                              -- 1º dia do mês de competência (null p/ avulsa)
  base_amount     numeric(12,2) NOT NULL,
  adjustment      numeric(12,2) NOT NULL DEFAULT 0,  -- acréscimo/desconto avulso (RN-011)
  fine_amount     numeric(12,2) NOT NULL DEFAULT 0,  -- calculado pós-vencimento (RN-012)
  interest_amount numeric(12,2) NOT NULL DEFAULT 0,
  paid_amount     numeric(12,2) NOT NULL DEFAULT 0,  -- soma dos payments (RN-041)
  due_date        date NOT NULL,
  status          text NOT NULL DEFAULT 'scheduled'
                  CHECK (status IN ('scheduled','issued','paid','paid_late','overdue',
                                    'written_off','canceled')),           -- RN-014
  via             text CHECK (via IN ('pix_auto','pix_qr','manual_cash','manual_card','manual_other')),
  paid_at         timestamptz,
  description     text,                              -- ex.: "Mensalidade Julho/2026 — Plano Fit"
  created_at      timestamptz NOT NULL DEFAULT now(),
  UNIQUE (contract_id, competence)                   -- idempotência da geração (RN-010)
);
CREATE INDEX ix_charge_today   ON charge (tenant_id, due_date, status);
CREATE INDEX ix_charge_overdue ON charge (tenant_id, status) WHERE status IN ('issued','overdue');

CREATE TABLE charge_event (                           -- trilha completa (RN-014)
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  tenant_id   uuid NOT NULL,
  charge_id   uuid NOT NULL REFERENCES charge(id),
  event       text NOT NULL,                          -- created, issued, qr_reissued, payment_received,
                                                      -- dunning_step_sent, promise_registered, written_off...
  detail      jsonb NOT NULL DEFAULT '{}',
  actor       text NOT NULL DEFAULT 'system',         -- system | user:<id> | webhook:<provider>
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_chevent_charge ON charge_event (charge_id, created_at);

CREATE TABLE pix_document (                           -- QRs e instruções emitidas no PSP
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id    uuid NOT NULL REFERENCES tenant(id),
  charge_id    uuid NOT NULL REFERENCES charge(id),
  doc_type     text NOT NULL CHECK (doc_type IN ('cob','cobr')),   -- QR dinâmico | instrução Pix Automático
  txid         text NOT NULL,
  amount       numeric(12,2) NOT NULL,
  copy_paste   text,                                  -- brcode (null p/ cobr)
  status       text NOT NULL DEFAULT 'active'
               CHECK (status IN ('active','expired','superseded','settled','failed','canceled')),
  attempt_no   smallint NOT NULL DEFAULT 1,           -- retentativas do Pix Automático (RN-023)
  expires_at   timestamptz,
  raw_psp_payload jsonb,
  created_at   timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, txid)
);

CREATE TABLE payment (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id    uuid NOT NULL REFERENCES tenant(id),
  charge_id    uuid NOT NULL REFERENCES charge(id),
  pix_document_id uuid REFERENCES pix_document(id),
  amount       numeric(12,2) NOT NULL,
  method       text NOT NULL CHECK (method IN ('pix_auto','pix','cash','card','other')),
  e2eid        text,                                  -- endToEndId Pix (idempotência RN-040)
  reversed     boolean NOT NULL DEFAULT false,        -- RN-042
  reversed_at  timestamptz,
  received_at  timestamptz NOT NULL,
  registered_by uuid REFERENCES app_user(id),         -- baixa manual (RN-015)
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_payment_e2eid ON payment (tenant_id, e2eid) WHERE e2eid IS NOT NULL;

-- ============================================================
-- RÉGUA (DUNNING) E MENSAGERIA
-- ============================================================
CREATE TABLE dunning_policy (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id   uuid NOT NULL REFERENCES tenant(id),
  name        text NOT NULL DEFAULT 'Padrão',
  is_default  boolean NOT NULL DEFAULT true,
  UNIQUE (tenant_id, name)
);

CREATE TABLE dunning_step (                           -- RN-030
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  policy_id   uuid NOT NULL REFERENCES dunning_policy(id) ON DELETE CASCADE,
  offset_days int NOT NULL,                           -- negativo = antes do vencimento
  template_key text NOT NULL,                         -- ref. message_template
  enabled     boolean NOT NULL DEFAULT true,
  UNIQUE (policy_id, offset_days)
);

CREATE TABLE message_template (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id   uuid NOT NULL REFERENCES tenant(id),
  key         text NOT NULL,                          -- reminder_d3, due_today, overdue_1, receipt, pixauto_invite...
  channel     text NOT NULL DEFAULT 'whatsapp' CHECK (channel IN ('whatsapp','email')),
  meta_template_name text,                            -- nome aprovado na Meta (Cloud API)
  body        text NOT NULL,                          -- corpo com variáveis {{nome}}, {{valor}}, {{pix}}...
  status      text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft','pending_approval','approved','rejected')),
  UNIQUE (tenant_id, key, channel)
);

CREATE TABLE message_outbox (                         -- passos agendados + qualquer msg a enviar
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  payer_id      uuid NOT NULL REFERENCES payer(id),
  charge_id     uuid REFERENCES charge(id),
  template_key  text NOT NULL,
  payload       jsonb NOT NULL DEFAULT '{}',          -- variáveis resolvidas no envio
  scheduled_for timestamptz NOT NULL,
  status        text NOT NULL DEFAULT 'scheduled'
                CHECK (status IN ('scheduled','claimed','sent',
                                  'awaiting_manual','sent_manual',              -- canal assistido (RN-037/038)
                                  'skipped_paid','skipped_optout',
                                  'skipped_window','failed','canceled')),
  claimed_at    timestamptz,
  sent_at       timestamptz,
  fail_reason   text,
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_outbox_due ON message_outbox (scheduled_for, status) WHERE status = 'scheduled';
CREATE INDEX ix_outbox_manual ON message_outbox (tenant_id, status) WHERE status = 'awaiting_manual';  -- lista do dia (RN-037)

CREATE TABLE message_log (                            -- espelho do que saiu/entrou (RN-036)
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  payer_id      uuid REFERENCES payer(id),
  charge_id     uuid REFERENCES charge(id),
  direction     text NOT NULL CHECK (direction IN ('outbound','inbound')),
  channel       text NOT NULL DEFAULT 'whatsapp'
                CHECK (channel IN ('whatsapp','wa_link','email')),  -- wa_link = envio assistido (RN-038)
  wa_message_id text,
  template_key  text,
  body_preview  text,                                 -- truncado/mascarado
  delivery      text CHECK (delivery IN ('queued','sent','delivered','read','failed','manual')),  -- manual = wa_link (RN-038)
  cost_estimate numeric(10,4),
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_msglog_waid ON message_log (tenant_id, wa_message_id) WHERE wa_message_id IS NOT NULL;

CREATE TABLE payer_reply (                            -- fila de respostas (RN-034/035)
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id    uuid NOT NULL REFERENCES tenant(id),
  payer_id     uuid NOT NULL REFERENCES payer(id),
  charge_id    uuid REFERENCES charge(id),
  message_log_id uuid REFERENCES message_log(id),
  body         text NOT NULL,
  status       text NOT NULL DEFAULT 'pending'
               CHECK (status IN ('pending','handled_paid','handled_promise','handled_other','ignored')),
  promise_date date,                                  -- RN-035
  handled_by   uuid REFERENCES app_user(id),
  handled_at   timestamptz,
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_reply_pending ON payer_reply (tenant_id, status) WHERE status = 'pending';

-- ============================================================
-- EVENTOS EXTERNOS, JOBS, BILLING DO SAAS
-- ============================================================
CREATE TABLE webhook_event (                          -- payload bruto de PSP/Meta (auditoria + replay)
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  provider     text NOT NULL CHECK (provider IN ('efi','asaas','meta')),
  external_id  text,                                  -- id/e2eid p/ dedupe
  payload      jsonb NOT NULL,
  signature_ok boolean NOT NULL,
  processed    boolean NOT NULL DEFAULT false,
  processed_at timestamptz,
  error        text,
  received_at  timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_webhook_dedupe ON webhook_event (provider, external_id) WHERE external_id IS NOT NULL;

CREATE TABLE job_run (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  job_name    text NOT NULL,                          -- charge-generation, dunning-scheduler, pix-auto-instruction...
  tenant_id   uuid,                                   -- null = execução global
  started_at  timestamptz NOT NULL DEFAULT now(),
  finished_at timestamptz,
  ok          boolean,
  stats       jsonb NOT NULL DEFAULT '{}'
);

CREATE TABLE tenant_subscription (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id) UNIQUE,
  plan          text NOT NULL CHECK (plan IN ('gratis','essencial','profissional','business')),  -- 'gratis' = piso permanente (RN-054); linha criada no cadastro
  monthly_price numeric(12,2) NOT NULL,
  charge_quota  int NOT NULL,                         -- cobranças emitidas/mês (RN-050)
  msg_fair_use  int NOT NULL,                         -- msgs por cobrança (RN-051)
  overage_price numeric(12,4) NOT NULL,
  billing_day   smallint NOT NULL DEFAULT 5,
  started_at    timestamptz NOT NULL DEFAULT now(),
  canceled_at   timestamptz
);

CREATE TABLE usage_counter (
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  month         date NOT NULL,                        -- 1º dia do mês
  charges_issued int NOT NULL DEFAULT 0,
  msgs_sent     int NOT NULL DEFAULT 0,
  msg_cost_brl  numeric(12,4) NOT NULL DEFAULT 0,
  PRIMARY KEY (tenant_id, month)
);

CREATE TABLE audit_log (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  tenant_id   uuid,
  user_id     uuid,
  action      text NOT NULL,                          -- 'contract.cancel', 'charge.write_off', ...
  entity      text,
  entity_id   uuid,
  detail      jsonb,
  ip          inet,
  created_at  timestamptz NOT NULL DEFAULT now()
);

-- ============================================================
-- GLOBAIS
-- ============================================================
CREATE TABLE regulatory_params (                      -- RN-090
  key         text NOT NULL,                          -- 'pixauto.instruction_window_days', 'pixauto.max_retries'...
  value       jsonb NOT NULL,
  valid_from  date NOT NULL,
  PRIMARY KEY (key, valid_from)
);

CREATE TABLE holiday (
  day         date PRIMARY KEY,
  name        text NOT NULL,
  scope       text NOT NULL DEFAULT 'national'        -- v1.1: municipal por tenant
);
```

## 3. Decisões de modelagem

1. **`charge` guarda componentes do valor separados** (base, ajuste, multa, juros, pago) — total é derivado (`base+adjustment+fine+interest`); a memória de cálculo (US-3.3) sai direto das colunas + `charge_event`.
2. **`pix_document` separa a cobrança (conceito) do artefato no PSP**: uma cobrança pode ter N QRs (reemissões com valor atualizado) e N instruções de Pix Automático (retentativas) — cada um com `txid` próprio; a conciliação casa `e2eid → txid → charge`.
3. **Outbox própria (`message_outbox`) em vez de fila externa** — dá visibilidade SQL ("o que vai sair hoje"), permite `SKIP LOCKED` para concorrência e o cancelamento atômico da RN-031 (`UPDATE ... SET status='skipped_paid' WHERE charge_id=? AND status='scheduled'`).
4. **`webhook_event` bruto sempre gravado antes de processar** — replay seguro, debug de produção e prova em disputa ("o PSP enviou X às Y").
5. **Unicidade `(contract_id, competence)`** é a proteção final contra dupla cobrança — mesmo que o job rode 2x, o INSERT falha silenciosamente (upsert ignore).
6. **Particionamento adiado**: `message_log`/`charge_event` por range mensal quando >10M linhas; scripts prontos, não aplicados no MVP.
7. **Exclusão de pagador é soft (`deleted_at`)** + anonimização em job (doc 08 §5): histórico financeiro precisa sobreviver para o tenant (obrigação fiscal/contratual).
8. **BR Code estático (RN-039) não gera `pix_document`**: é derivado (chave + valor do dia) e recalculado a cada exibição — não há artefato no PSP nem `txid` conciliável. `pix_document` continua exclusivo de documentos emitidos em PSP (`cob`/`cobr`). O envio assistido fica registrado só em `message_outbox`/`message_log`.

## 4. Migrações V3 e V4 (escritas; aplicadas em dev/test — pendentes em produção)

> **V3 — modelo trial+piso e Asaas padrão** (`V3__reverse_trial_asaas.sql`):
> - `tenant.status`: valor `'free'` no `CHECK` (piso Grátis pós-trial, RN-054); no cadastro, `trial_ends_at = now() + interval '14 days'` (RN-052).
> - `tenant.first_paid_at`: nova coluna (conversão trial→pago).
> - `psp_connection.provider`: `DEFAULT 'asaas'` e `CHECK ('asaas','efi')` — Asaas como padrão self-service; backfill de `tenant_subscription plan='gratis'`.
> - Job diário de expiração (`TrialExpiryJob`): `trial` com `trial_ends_at < now()` e sem assinatura → `status='free'`.
>
> **V4 — termo de cobrança horizontal** (`V4__billing_term.sql`): `tenant.billing_term text NOT NULL DEFAULT 'mensalidade'` — a palavra da cobrança por tenant (mensalidade/contribuição/taxa/parcela), derivada do segmento no cadastro (`Segments.defaultTerm`) e editável nas configurações; consumida pelos templates via `{{cobranca}}`. Torna o produto **horizontal** sem fork de template por vertical (doc 01/02).
>
> Ambas já rodam em dev/test (suíte verde com `clean-at-start`); **falta aplicá-las no banco de produção**.
