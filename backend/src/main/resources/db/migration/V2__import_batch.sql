-- US-2.2: importação de planilha com simulação → confirmação → rollback 24h (doc 07 §4)
CREATE TABLE import_batch (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  filename      text,
  status        text NOT NULL DEFAULT 'simulated'
                CHECK (status IN ('simulated','confirmed','rolled_back','expired')),
  total_rows    int NOT NULL DEFAULT 0,
  valid_rows    int NOT NULL DEFAULT 0,
  error_report  jsonb NOT NULL DEFAULT '[]',
  simulation    jsonb NOT NULL DEFAULT '{}',
  created_by    uuid REFERENCES app_user(id),
  created_at    timestamptz NOT NULL DEFAULT now(),
  confirmed_at  timestamptz,
  rolled_back_at timestamptz
);

ALTER TABLE payer    ADD COLUMN import_batch_id uuid REFERENCES import_batch(id);
ALTER TABLE contract ADD COLUMN import_batch_id uuid REFERENCES import_batch(id);
