-- ============================================================
-- V3 — Modelo reverse trial (RN-052/054) + Asaas como PSP padrão (doc 05 §4)
-- ============================================================

-- tenant.status ganha 'free' = piso Grátis permanente pós-trial (RN-054)
ALTER TABLE tenant DROP CONSTRAINT tenant_status_check;
ALTER TABLE tenant ADD CONSTRAINT tenant_status_check
  CHECK (status IN ('trial','free','active','past_due','blocked','suspended','churned'));

-- Conversão trial→pago (NULL enquanto trial/piso)
ALTER TABLE tenant ADD COLUMN first_paid_at timestamptz;

-- Asaas = PSP padrão self-service (API key); Efí = avançado (mTLS)
ALTER TABLE psp_connection ALTER COLUMN provider SET DEFAULT 'asaas';
ALTER TABLE psp_connection DROP CONSTRAINT psp_connection_provider_check;
ALTER TABLE psp_connection ADD CONSTRAINT psp_connection_provider_check
  CHECK (provider IN ('asaas','efi'));

-- Piso permanente garantido para todo tenant (doc 05 §4): linha plan='gratis' para quem não tem.
-- Franquias zeradas: RN-050/051 valem só para planos pagos — o piso usa RN-054 (10 pagadores).
INSERT INTO tenant_subscription (tenant_id, plan, monthly_price, charge_quota, msg_fair_use, overage_price)
SELECT t.id, 'gratis', 0, 0, 0, 0
  FROM tenant t
 WHERE NOT EXISTS (SELECT 1 FROM tenant_subscription s WHERE s.tenant_id = t.id);

UPDATE tenant_subscription SET charge_quota = 0, msg_fair_use = 0 WHERE plan = 'gratis';

-- Tenants do modelo antigo ("Grátis sem expiração" nasciam 'active' sem trial_ends_at):
-- entram no reverse trial com 14 dias cheios a partir de agora (RN-052).
UPDATE tenant t
   SET status = 'trial',
       trial_ends_at = now() + interval '14 days'
 WHERE t.status = 'active'
   AND t.trial_ends_at IS NULL
   AND t.first_paid_at IS NULL
   AND NOT EXISTS (SELECT 1 FROM tenant_subscription s
                    WHERE s.tenant_id = t.id AND s.plan <> 'gratis' AND s.canceled_at IS NULL);
