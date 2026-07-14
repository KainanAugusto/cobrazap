# 06 — API · CobraZap

> REST JSON sob `/api/v1`. Auth: `Authorization: Bearer <JWT>` (15 min) + refresh rotativo (30 d). Erros RFC 7807. Paginação por página no MVP (`?page=&limit=`, default 50; cursor fica para a v1.1 se as listas crescerem). POSTs críticos aceitam `Idempotency-Key` (obrigatório em baixa manual e emissão avulsa). Datas ISO-8601 UTC; valores em string decimal (`"149.90"`).

## 1. Auth e conta

| Método | Rota | Descrição |
|---|---|---|
| POST | `/auth/register` | cria tenant + owner (nome, e-mail, senha, segmento) |
| POST | `/auth/login` · `/auth/refresh` | tokens |
| GET | `/me` | usuário + tenant + papel + onboarding + **`status` (`trial`/`free`/`active`...), `trial_ends_at`, `trial_days_left`** |
| GET/PUT | `/tenant/settings` | janela de envio, multa/juros default, `lead_days`, tom |
| CRUD | `/users` | equipe e papéis (RN-060) |
| POST | `/connections/psp` | conecta PSP → testa (health check) e salva cifrado. **Asaas (padrão):** `{provider:"asaas", api_key, pix_key}` — só API key, sem certificado. **Efí (avançado):** `{provider:"efi", client_id, client_secret, cert_p12_base64, pix_key}` |
| POST | `/connections/psp/test` · `/connections/whatsapp` ... | validações (Cloud API é conexão opcional; até conectar, opera assistido) |

## 2. Pagadores, planos, contratos

| Método | Rota | Descrição |
|---|---|---|
| GET/POST | `/payers` · PUT/DELETE `/payers/{id}` | CRUD (delete = soft) |
| GET | `/payers/{id}/export` | LGPD (doc 08 §2): exporta dados do pagador em JSON (acesso/portabilidade) — owner/manager, auditado |
| POST | `/payers/{id}/anonymize` | LGPD (doc 08 §2): anonimiza mantendo os fatos financeiros — owner/manager, auditado |
| POST | `/payers/import` | multipart CSV/XLSX → `{import_id}` (async) |
| GET | `/imports/{id}` | status, relatório de erros, simulação (US-2.2) |
| POST | `/imports/{id}/confirm` · `/rollback` | efetiva / desfaz (≤24h) |
| CRUD | `/plans` | planos |
| GET/POST | `/contracts` | criar exige `payer_id, plan_id, due_day, start_date` |
| POST | `/contracts/{id}/pause` · `/resume` · `/cancel` | RN-004/005 (cancel: `{reason}`) |
| POST | `/contracts/{id}/change-amount` | reajuste (RN-006): `{new_amount, effective_from}` |

## 3. Cobranças e pagamentos

| Método | Rota | Descrição |
|---|---|---|
| GET | `/charges?status=&due_from=&due_to=&payer=&q=` | lista (suporta visão "hoje") |
| GET | `/charges/{id}` | detalhe + memória de cálculo + timeline (`charge_event` + mensagens) |
| POST | `/charges` | avulsa: `{payer_id, amount, due_date, description}` |
| POST | `/charges/{id}/settle-manual` | baixa manual `{method, amount?, note}` (RN-015) — Idempotency-Key |
| POST | `/charges/{id}/cancel` · `/write-off` | com `{reason}` |
| POST | `/charges/{id}/resend` | reenvia último passo aplicável agora (respeita janela/opt-out) |
| GET | `/payments?from=&to=` | pagamentos (export contábil) |

**Objeto `charge` (exemplo de resposta):**
```json
{
  "id": "6f2c...",
  "payer": {"id": "9a1b...", "name": "João Souza", "phone_e164": "+5544999998888"},
  "contract_id": "77aa...",
  "kind": "recurring",
  "competence": "2026-07-01",
  "description": "Mensalidade Julho/2026 — Plano Fit",
  "amounts": {"base": "119.90", "adjustment": "0.00", "fine": "2.40", "interest": "0.44",
               "paid": "0.00", "total_due": "122.74"},
  "due_date": "2026-07-10",
  "status": "overdue",
  "via": null,
  "active_pix": {"txid": "czp6f2c...", "copy_paste": "00020126...", "expires_at": "2026-07-31T23:59:59Z"},
  "pix_authorization_status": "active",
  "next_dunning_step": {"template_key": "overdue_2", "scheduled_for": "2026-07-13T11:30:00Z"}
}
```

## 4. Pix Automático

> **Estado:** domínio implementado (convite/funil/reenvio/cancelamento/página pública); a
> recorrência REAL no PSP é `TODO(sandbox-asaas)` — sem o adapter, o convite fica `invited`
> (sem `psp_rec_id`) e o cancelamento com recorrência no PSP responde 501 `pixauto-pending-psp`.

| Método | Rota | Descrição |
|---|---|---|
| POST | `/pix-authorizations/invite` | `{contract_ids: [...]}` → cria recorrências + envia convites (lote) |
| GET | `/pix-authorizations?status=` | funil de adesões (US-4.2) |
| POST | `/pix-authorizations/{id}/resend-invite` | limites RN-020 |
| POST | `/pix-authorizations/{id}/cancel` | cancela recorrência no PSP |
| GET | `/join/{join_token}` | **pública** — página de adesão (dados mínimos + QR/link do banco) |

## 5. Régua e mensagens

### 5.1 Envio assistido (trial + piso Grátis, e pago sem Cloud API — RN-037/038)

| Método | Rota | Descrição |
|---|---|---|
| GET | `/send-tasks?date=today` | lista do dia: tarefas agregadas por pagador, com mensagem resolvida e link wa.me |
| POST | `/send-tasks/{id}/mark-sent` | marca `sent_manual` (chamado no clique; idempotente) |
| POST | `/send-tasks/{id}/unmark` | desfazer (volta a `awaiting_manual`) |
| GET | `/pix/static-preview?amount=` | QR + copia-e-cola do BR Code estático (validação da chave no onboarding, RN-039) |

**Objeto `send_task` (exemplo):**
```json
{
  "id": "3bd1...",
  "payer": {"id": "9a1b...", "name": "João Souza", "phone_e164": "+5544999998888"},
  "charges": [{"charge_id": "6f2c...", "description": "Mensalidade Julho/2026 — Plano Fit", "total_due": "122.74"}],
  "template_key": "overdue_2",
  "message_text": "Olá João! Sua mensalidade de julho está em aberto (R$ 122,74)...\n\nPix copia-e-cola:\n00020126...",
  "wa_link": "https://wa.me/5544999998888?text=Ol%C3%A1%20Jo%C3%A3o...",
  "suggested_window": "hoje até 20:00",
  "status": "awaiting_manual"
}
```

### 5.2 Régua e templates

| Método | Rota | Descrição |
|---|---|---|
| GET/PUT | `/dunning-policies/{id}` | passos, offsets, on/off (RN-030) |
| GET/PUT | `/templates` | textos por chave; dispara aprovação Meta quando aplicável |
| POST | `/templates/preview` | envia teste p/ celular do usuário logado |
| GET | `/outbox?date=today` | o que vai sair hoje (transparência operacional) |
| GET | `/replies?status=pending` | fila de respostas (RN-034) |
| POST | `/replies/{id}/handle` | `{resolution: "paid"|"promise"|"other", promise_date?}` (RN-035) |

## 6. Dashboard e relatórios

| Método | Rota | Descrição |
|---|---|---|
| GET | `/dashboard/today` | painel "hoje" (RN-044): contagens + listas resumidas |
| GET | `/dashboard/monthly?month=` | previsto×recebido×atraso, evolução 6m, recuperado pela régua (US-7.3). **Piso Grátis → 402 `trial-expired`** (doc 10 §2: piso tem só o painel "hoje") |
| GET | `/reports/charges.csv?from=&to=` · `/reports/payments.csv` | exportações — **sem gate de plano** (portabilidade RN-053/LGPD, disponível até no piso) |
| GET | `/billing/usage` | consumo do mês vs. franquia + excedente + aviso 80% (RN-050); plano, status, trial |
| GET | `/billing/plans` | catálogo dos planos pagos (fonte única `PlanCatalog`) p/ a tela de Assinatura |
| POST | `/billing/subscribe` | `{plan}` — ativa/troca o plano (pago → `status=active` + `first_paid_at`, RN-052; `gratis` → downgrade ao piso, RN-054). Owner. Cobrança financeira em si é externa/manual no beta (doc 10 §6) |

## 7. Webhooks INBOUND

| Rota | Origem | Segurança | Processamento |
|---|---|---|---|
| `POST /webhooks/{psp}/pix` | PSP — Pix recebido (`{psp}` = `asaas` padrão, `efi` opcional) | token/assinatura do PSP + validação `txid` conhecido | grava `webhook_event` → responde 200 <500 ms → processa async (baixa RN-040) |
| `POST /webhooks/{psp}/pixauto` | PSP — eventos de recorrência e cobrança recorrente (Pix Automático) | idem | ativação/revogação (RN-024), débito ok/falho (RN-023) |
| `GET/POST /webhooks/meta` | Meta Cloud API (status de entrega + inbound msgs) | verify token (GET) + `X-Hub-Signature-256` (POST) | status → `message_log`; inbound → `payer_reply` + detecção "PARAR" (RN-033) |

**Regras de implementação:** endpoint só valida assinatura, grava bruto e enfileira — nunca processa inline; dedupe por `(provider, external_id)`; DLQ lógica (`webhook_event.error`) com tela interna de reprocessamento.

## 8. Erros (RFC 7807) — exemplos de códigos de negócio

| `type` (sufixo) | HTTP | Quando |
|---|---|---|
| `psp-not-connected` | 409 | ação Pix sem conexão PSP validada |
| `charge-not-payable` | 409 | baixa/cancelamento em estado incompatível (RN-014) |
| `quota-exceeded` | 402 | franquia estourada em ação bloqueável (RN-050) |
| `free-plan-limit` | 402 | limite do piso Grátis atingido ao criar pagador/cobrança (RN-054) |
| `trial-expired` | 402 | trial de 14 dias expirou sem assinatura → tenant no piso Grátis; recurso pago solicitado exige assinar (RN-052) |
| `pix-key-missing` | 409 | tarefa assistida sem chave Pix configurada e sem PSP (RN-039) |
| `payer-opted-out` | 409 | reenvio p/ pagador com opt-out (RN-033) |
| `duplicate-competence` | 409 | tentativa de 2ª cobrança no ciclo (RN-010) |
| `regulatory-window` | 422 | instrução Pix Automático fora da janela (RN-021) |

## 9. Webhooks OUTBOUND (v1.1 — integrações do tenant)

`POST` no endpoint do tenant, HMAC-SHA256 (`X-CobraZap-Signature`), retry exponencial 24h:
```json
{"event":"charge.paid","data":{"charge_id":"...","payer_id":"...","amount":"122.74","via":"pix_auto","paid_at":"..."}}
{"event":"charge.overdue","data":{...}}
{"event":"authorization.revoked","data":{...}}
```
