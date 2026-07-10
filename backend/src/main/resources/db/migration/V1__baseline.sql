-- ============================================================
-- CobraZap · V1 baseline — schema completo (doc 05)
-- ============================================================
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
  segment       text,                                -- academia, escolinha, curso, clinica, outro
  timezone      text NOT NULL DEFAULT 'America/Sao_Paulo',
  status        text NOT NULL DEFAULT 'trial'
                CHECK (status IN ('trial','active','past_due','blocked','suspended','churned')),
  send_channel  text NOT NULL DEFAULT 'assisted'
                CHECK (send_channel IN ('assisted','automatic')),  -- RN-037
  pix_static_key text,                               -- chave Pix p/ BR Code estático (RN-039)
  settings      jsonb NOT NULL DEFAULT '{}',         -- janela de envio, tom, multa/juros default, lead_days
  onboarding    jsonb NOT NULL DEFAULT '{}',         -- progresso do wizard
  trial_ends_at timestamptz,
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
CREATE INDEX ix_appuser_email ON app_user (email);

CREATE TABLE refresh_token (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id       uuid NOT NULL REFERENCES app_user(id),
  token_hash    text NOT NULL UNIQUE,                -- sha-256 do token (rotativo, doc 06)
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
  provider        text NOT NULL DEFAULT 'efi' CHECK (provider IN ('efi','asaas')),
  credentials_enc bytea NOT NULL,                    -- client_id/secret + cert mTLS (AES-256-GCM)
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
  waba_id         text,
  phone_number_id text,
  credentials_enc bytea,
  cred_key_id     text,
  quality_rating  text,                              -- GREEN/YELLOW/RED
  status          text NOT NULL DEFAULT 'pending'
                  CHECK (status IN ('pending','connected','restricted','banned','error')),
  created_at      timestamptz NOT NULL DEFAULT now()
);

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
  wa_invalid    boolean NOT NULL DEFAULT false,      -- RN-036
  credit_balance numeric(12,2) NOT NULL DEFAULT 0,   -- RN-041
  created_at    timestamptz NOT NULL DEFAULT now(),
  deleted_at    timestamptz,
  UNIQUE (tenant_id, phone_e164)
);

CREATE TABLE plan (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  name          text NOT NULL,
  amount        numeric(12,2) NOT NULL CHECK (amount > 0),
  periodicity   text NOT NULL DEFAULT 'monthly' CHECK (periodicity IN ('monthly')),
  fine_pct      numeric(5,2),                        -- null = default do tenant (limite 2.00) RN-012
  interest_pct_month numeric(5,2),                   -- limite 1.00
  punctuality_discount numeric(12,2),                -- RN-013
  is_active     boolean NOT NULL DEFAULT true,
  created_at    timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, name)
);

CREATE TABLE contract (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  payer_id      uuid NOT NULL REFERENCES payer(id),
  plan_id       uuid NOT NULL REFERENCES plan(id),
  amount        numeric(12,2) NOT NULL,              -- valor efetivo RN-002
  due_day       smallint NOT NULL CHECK (due_day BETWEEN 1 AND 28),
  start_date    date NOT NULL,
  billing_mode  text NOT NULL DEFAULT 'manual' CHECK (billing_mode IN ('auto','manual')),  -- RN-002
  status        text NOT NULL DEFAULT 'active'
                CHECK (status IN ('active','paused','canceled')),
  paused_at     timestamptz,
  canceled_at   timestamptz,
  cancel_reason text,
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
  psp_rec_id      text,                              -- idRec no PSP
  join_token      text NOT NULL UNIQUE,              -- RN-026
  amount          numeric(12,2) NOT NULL,            -- RN-025
  status          text NOT NULL DEFAULT 'invited'
                  CHECK (status IN ('invited','pending','active','rejected','revoked','expired','error')),
  invited_at      timestamptz NOT NULL DEFAULT now(),
  activated_at    timestamptz,
  revoked_at      timestamptz,
  retry_enabled   boolean NOT NULL DEFAULT true,     -- RN-023
  raw_psp_payload jsonb
);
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
  competence      date,                              -- 1º dia do mês (null p/ avulsa)
  base_amount     numeric(12,2) NOT NULL,
  adjustment      numeric(12,2) NOT NULL DEFAULT 0,  -- RN-011
  fine_amount     numeric(12,2) NOT NULL DEFAULT 0,  -- RN-012
  interest_amount numeric(12,2) NOT NULL DEFAULT 0,
  paid_amount     numeric(12,2) NOT NULL DEFAULT 0,  -- RN-041
  due_date        date NOT NULL,
  status          text NOT NULL DEFAULT 'scheduled'
                  CHECK (status IN ('scheduled','issued','paid','paid_late','overdue',
                                    'written_off','canceled')),           -- RN-014
  via             text CHECK (via IN ('pix_auto','pix_qr','manual_cash','manual_card','manual_other')),
  paid_at         timestamptz,
  description     text,
  created_at      timestamptz NOT NULL DEFAULT now(),
  UNIQUE (contract_id, competence)                   -- RN-010
);
CREATE INDEX ix_charge_today   ON charge (tenant_id, due_date, status);
CREATE INDEX ix_charge_overdue ON charge (tenant_id, status) WHERE status IN ('issued','overdue');

CREATE TABLE charge_event (                           -- RN-014
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  tenant_id   uuid NOT NULL,
  charge_id   uuid NOT NULL REFERENCES charge(id),
  event       text NOT NULL,
  detail      jsonb NOT NULL DEFAULT '{}',
  actor       text NOT NULL DEFAULT 'system',         -- system | user:<id> | webhook:<provider>
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_chevent_charge ON charge_event (charge_id, created_at);

CREATE TABLE pix_document (                           -- QRs e instruções emitidas no PSP
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id    uuid NOT NULL REFERENCES tenant(id),
  charge_id    uuid NOT NULL REFERENCES charge(id),
  doc_type     text NOT NULL CHECK (doc_type IN ('cob','cobr')),
  txid         text NOT NULL,
  amount       numeric(12,2) NOT NULL,
  copy_paste   text,                                  -- brcode (null p/ cobr)
  status       text NOT NULL DEFAULT 'active'
               CHECK (status IN ('active','expired','superseded','settled','failed','canceled')),
  attempt_no   smallint NOT NULL DEFAULT 1,           -- RN-023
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
  e2eid        text,                                  -- RN-040
  reversed     boolean NOT NULL DEFAULT false,        -- RN-042
  reversed_at  timestamptz,
  received_at  timestamptz NOT NULL,
  registered_by uuid REFERENCES app_user(id),         -- RN-015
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
  template_key text NOT NULL,
  enabled     boolean NOT NULL DEFAULT true,
  UNIQUE (policy_id, offset_days)
);

CREATE TABLE message_template (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id   uuid NOT NULL REFERENCES tenant(id),
  key         text NOT NULL,                          -- reminder_d3, due_today, overdue_1...
  channel     text NOT NULL DEFAULT 'whatsapp' CHECK (channel IN ('whatsapp','email')),
  meta_template_name text,
  body        text NOT NULL,                          -- variáveis {{nome}}, {{valor}}, {{pix}}...
  status      text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft','pending_approval','approved','rejected')),
  UNIQUE (tenant_id, key, channel)
);

CREATE TABLE message_outbox (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  payer_id      uuid NOT NULL REFERENCES payer(id),
  charge_id     uuid REFERENCES charge(id),
  template_key  text NOT NULL,
  payload       jsonb NOT NULL DEFAULT '{}',
  scheduled_for timestamptz NOT NULL,
  status        text NOT NULL DEFAULT 'scheduled'
                CHECK (status IN ('scheduled','claimed','sent',
                                  'awaiting_manual','sent_manual',              -- RN-037/038
                                  'skipped_paid','skipped_optout',
                                  'skipped_window','failed','canceled')),
  claimed_at    timestamptz,
  sent_at       timestamptz,
  fail_reason   text,
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_outbox_due ON message_outbox (scheduled_for, status) WHERE status = 'scheduled';
CREATE INDEX ix_outbox_manual ON message_outbox (tenant_id, status) WHERE status = 'awaiting_manual';

CREATE TABLE message_log (                            -- RN-036
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  payer_id      uuid REFERENCES payer(id),
  charge_id     uuid REFERENCES charge(id),
  direction     text NOT NULL CHECK (direction IN ('outbound','inbound')),
  channel       text NOT NULL DEFAULT 'whatsapp'
                CHECK (channel IN ('whatsapp','wa_link','email')),  -- wa_link = assistido (RN-038)
  wa_message_id text,
  template_key  text,
  body_preview  text,
  delivery      text CHECK (delivery IN ('queued','sent','delivered','read','failed','manual')),
  cost_estimate numeric(10,4),
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_msglog_waid ON message_log (tenant_id, wa_message_id) WHERE wa_message_id IS NOT NULL;

CREATE TABLE payer_reply (                            -- RN-034/035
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
CREATE TABLE webhook_event (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  provider     text NOT NULL CHECK (provider IN ('efi','asaas','meta')),
  external_id  text,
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
  job_name    text NOT NULL,
  tenant_id   uuid,
  started_at  timestamptz NOT NULL DEFAULT now(),
  finished_at timestamptz,
  ok          boolean,
  stats       jsonb NOT NULL DEFAULT '{}'
);

CREATE TABLE tenant_subscription (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id) UNIQUE,
  plan          text NOT NULL CHECK (plan IN ('gratis','essencial','profissional','business')),  -- RN-054
  monthly_price numeric(12,2) NOT NULL,
  charge_quota  int NOT NULL,                         -- RN-050
  msg_fair_use  int NOT NULL,                         -- RN-051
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
  key         text NOT NULL,
  value       jsonb NOT NULL,
  valid_from  date NOT NULL,
  PRIMARY KEY (key, valid_from)
);

CREATE TABLE holiday (
  day         date PRIMARY KEY,
  name        text NOT NULL,
  scope       text NOT NULL DEFAULT 'national'
);
