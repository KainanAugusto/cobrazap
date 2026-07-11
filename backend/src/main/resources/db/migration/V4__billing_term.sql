-- ============================================================
-- V4 — Termo de cobrança por tenant (posicionamento horizontal)
-- ============================================================
-- O produto é horizontal (qualquer negócio com recebimento recorrente). O núcleo já é agnóstico
-- de vertical; só a PALAVRA da cobrança variava por segmento. `billing_term` guarda esse termo
-- (mensalidade / contribuição / taxa / parcela…) e alimenta os templates via {{cobranca}},
-- evitando fork de template por vertical (doc 01/02/07).
ALTER TABLE tenant ADD COLUMN billing_term text NOT NULL DEFAULT 'mensalidade';
