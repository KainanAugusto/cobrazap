# 07 — Integrações · CobraZap

> Apenas **APIs de funcionalidade** — nenhuma integração com sistema do cliente. Três integrações: PSP Pix (**Asaas** padrão, **Efí** avançado), WhatsApp (Meta Cloud API) e e-mail transacional. Todas são **opcionais e self-service**: trial e piso Grátis operam sem nenhuma (§0); conectar cada uma é opt-in do tenant (colar 1 API key do Asaas em ~2 min; WhatsApp automático quando quiser). Nenhuma conexão externa é pré-requisito para operar.

## 0. Canal assistido — click-to-chat wa.me (plano Grátis, sem integração)

O envio assistido (RN-037/038) é o **default universal** (trial, piso Grátis e planos pagos que ainda não conectaram a Cloud API). Usa o esquema público **click-to-chat** do WhatsApp — não é API, não requer credencial, aprovação nem custo:

- **Formato**: `https://wa.me/<número E.164 sem '+'>?text=<mensagem URL-encoded>` (UTF-8, `encodeURIComponent`). Abre o app (mobile) ou WhatsApp Web (desktop) com a conversa e o texto pré-preenchidos; **quem aperta enviar é o humano**, do número dele.
- **Limites práticos**: manter a mensagem ≤ ~1.500 caracteres úteis (URLs muito longas degradam em alguns navegadores/Android); emojis e quebras de linha (`%0A`) funcionam; o BR Code copia-e-cola (~230 chars) cabe com folga.
- **Sem retorno de status**: não há confirmação de envio/entrega — o registro é o clique (RN-038), com desfazer. Limitação exibida na UI.
- **Boas práticas anti-bloqueio** (onboarding): envio 1-a-1 humano não é automação perante o WhatsApp, mas número que recebe muitas denúncias pode ser restringido — orientar tom educado (templates default), horário comercial (janela sugerida, RN-032) e respeitar pedido de parada manualmente (a UI marca o pagador com opt-out, RN-033).

### 0.1 Pix BR Code estático com valor (RN-039)

Gerado **localmente** (sem PSP) conforme o padrão EMV®/BCB de QR estático: chave Pix do tenant + valor + nome/cidade do recebedor + `txid` livre (até 25 chars, usado apenas como referência visual) + CRC16-CCITT. Biblioteca própria pequena (~200 linhas) com property tests contra vetores conhecidos.

**Trade-offs aceitos** (vs QR dinâmico de PSP): não expira, não notifica pagamento (conciliação manual, RN-015) e o `txid` do estático não é conciliável via API. É exatamente o gatilho de upgrade: PSP conectado → QR dinâmico + baixa automática assumem sem mudança de fluxo.

## 1. PSP Pix — Asaas (padrão, self-service) · Efí (avançado)

> Decisão (ADR-4, doc 04): **Asaas é o PSP padrão** porque o onboarding é 100% self-service — o tenant cola **uma API key** e pronto, sem certificado, sem mTLS. **Efí** fica como opção avançada (mTLS/Pix Automático nativo) para quem já tem conta. Ambos vivem atrás da mesma SPI `PixProvider`; trocar/somar provider é implementar um adapter, não mudar o produto. Em qualquer caso **a conta é do tenant** (ADR-1): o dinheiro cai direto na conta dele, nós nunca custodiamos.

### 1.1 Asaas (padrão)
- **Modelo de conexão**: o tenant gera uma **API key** no painel Asaas dele (Configurações → Integrações → API) e cola no CobraZap. Sem certificado, sem OAuth mTLS. Onboarding real de ~2 min — cabe no wizard (US-1.1) com prints; a secretária faz sozinha.
- **Autenticação**: header `access_token: <api_key>` em cada request (REST/JSON). API key cifrada AES-256-GCM (doc 08 §3).
- **APIs usadas** (nomes conforme doc Asaas vigente na implementação):
  | Recurso | Endpoint (aprox.) | Uso no CobraZap |
  |---|---|---|
  | Cobrança Pix dinâmica | `POST /v3/payments` (billingType `PIX`) + `GET /v3/payments/{id}/pixQrCode` | QR dinâmico da régua (copia-e-cola = `payload`) |
  | **Pix Automático (recorrência)** | recursos de recorrência/`subscriptions`/autorização Pix Automático | criar recorrência, obter artefato de adesão, cancelar (RN-020/024/026) |
  | **Cobrança recorrente** | geração da cobrança do ciclo + consulta de status | instrução de débito (RN-021), resultado, retentativa (RN-023) |
  | Webhook | painel/`POST /v3/webhooks` | registrar URL de notificação por tenant |
  | Estorno/devolução | `POST /v3/payments/{id}/refund` | devolução de pagamento a maior (RN-041, ação manual) |
- **Health check** no `connect`: uma chamada leve autenticada (ex.: `GET /v3/myAccount`) valida a API key na hora e marca `status='ok'`.

### 1.2 Efí (avançado, opcional)
- Para o tenant que prefere Efí (ou já a usa): aplicação Pix com `client_id`, `client_secret` e **certificado P12/mTLS**. Onboarding mais longo (criar aplicação no painel Efí, exportar o P12) — por isso é a opção avançada, não o default.
- APIs: OAuth `POST /oauth/token` (mTLS); QR dinâmico `PUT/GET /v2/cob/{txid}`; Pix Automático `POST/GET/PATCH /v2/rec` e `POST/GET /v2/cobr` (+ retentativa); webhook `PUT /v2/webhook/{chave}`; devolução `PUT /v2/pix/{e2eid}/devolucao/{id}`.
- O adapter `EfiPixProvider` encapsula tudo atrás da SPI `PixProvider`.

### 1.3 SPI `PixProvider` (comum aos dois)
Métodos (doc 04 §2): `healthCheck`, `createDynamicQr`, `fetchDocStatus`, `registerWebhook` (Fase 3) + `createRecurrence`, `getJoinArtifact`, `sendRecurringInstruction`, `requestRetry`, `cancelRecurrence` (Pix Automático, Fase 5). `AsaasPixProvider` é a **1ª implementação HTTP real** (destrava o desenvolvimento sem depender do sandbox Efí do fundador); `EfiPixProvider` segue depois.

### 1.4 Ciclos de estado (mapeamento PSP → domínio)
- Recorrência: criada → aguardando aprovação → **aprovada** (`pix_authorization.active`) / rejeitada / cancelada (→ `revoked`, RN-024).
- Cobrança recorrente: agendada → liquidada (**payment + paid**) / não paga (tentativa n) → retentativa (max regulatório) → falha final (→ `overdue` + fallback régua).
- QR dinâmico: ativa → concluída (payment) / removida/expirada (→ reemissão se ainda cobrável).

### 1.5 Sandbox e homologação
- **Asaas sandbox** para todo o desenvolvimento inicial (self-service, sem depender de credenciais do fundador). Roteiro de homologação (doc 09 §5) cobre: liquidação, retentativa, revogação, devolução, webhook duplicado, webhook fora de ordem.
- Efí entra na homologação depois, como 2º adapter validando a abstração da SPI.

## 2. WhatsApp — Meta Cloud API (oficial) — *envio automático opcional*

> **O envio automático é um power-up, não um requisito.** Todo tenant — inclusive os pagos — opera no envio assistido (`wa.me`, §0) por default. Conectar a Cloud API liga o envio **automático** da régua. Isso desacopla "pagar/operar" de "passar pela verificação de negócio da Meta" — que é lenta e fora do controle do tenant. Quem não quer conectar, segue no assistido para sempre, sem perda de funcionalidade central.

### 2.1 Por que oficial (e não Evolution) quando conectado
Mensagem de cobrança é notificação **iniciada pela empresa** → exige **template aprovado** (categoria *utility*) e número com boa reputação. API não-oficial arrisca ban do número do cliente — inaceitável num produto cuja entrega É a mensagem. Evolution API fica só para ambiente de dev (sem custo por mensagem).

### 2.2 Modelo de conexão (self-service via Embedded Signup)
- **Tech Provider da Meta**: CobraZap registra app no Meta Business, passa verificação de negócio e implementa **Embedded Signup** — o tenant conecta o número dele (novo ou existente) em um fluxo OAuth dentro do nosso painel; mensagens saem do número DO TENANT. **Embedded Signup é o caminho self-service priorizado** — é o que torna a ativação do automático autônoma.
- Fallback interino (enquanto o Embedded Signup não está aprovado, primeiros ~10 tenants): onboarding manual guiado (criar WABA no Business Manager do tenant + token de sistema). Não bloqueia o tenant: ele opera no assistido até conectar.
- Guardar: `waba_id`, `phone_number_id`, token (cifrado), qualidade do número (webhook `quality_update` → `whatsapp_connection.quality_rating`).

### 2.3 Templates (categoria utility) — conjunto do MVP
| Chave | Gatilho | Esqueleto (variáveis) |
|---|---|---|
| `pixauto_invite` | convite adesão | "{{1}}, ative o débito automático da sua mensalidade de {{2}}: {{3}}" |
| `reminder_d3` | D-3 | "Olá {{1}}! Sua mensalidade de {{2}} vence dia {{3}}. Pague com o Pix abaixo…" |
| `due_today` | D0 | idem, tom "vence hoje" |
| `overdue_1/2/3` | D+1/3/7 | tons progressivos (RN-030) + valor atualizado |
| `pre_suspension` | D+15 | último aviso (texto da política do tenant) |
| `receipt` | baixa | "Recebemos seu pagamento de {{1}} ({{2}}). Obrigado! — {{3}}" |
| `pixauto_debited_soon` | D-3 (modo auto) | aviso de débito automático próximo (RN-022) |
- Templates pré-aprovados no WABA-mãe e clonados/submetidos por tenant na conexão; personalização de texto do tenant passa por re-aprovação (status em `message_template.status`).
- Resposta do pagador abre **janela de 24h** → respostas do atendente (fila `payer_reply`) saem como mensagem livre dentro da janela, sem custo de template.

### 2.4 Custos (jul/2026 — conferir tabela Meta vigente)
- Utility no Brasil: ~US$ 0,008–0,015/mensagem entregue (≈ R$ 0,04–0,08). Régua típica (5 msgs) ≈ R$ 0,20–0,40/cobrança/mês.
- Mensagens dentro da janela de 24h (atendimento) não pagam template.
- Fair use no plano (RN-051): 8 msgs/cobrança; excedente repassado custo+30%. Medição em `message_log.cost_estimate` + fechamento mensal em `usage_counter`.

### 2.5 Webhooks Meta
- `messages` (inbound) → `payer_reply` + detecção opt-out ("PARAR", RN-033).
- `statuses` (sent/delivered/read/failed) → `message_log.delivery`; `failed` com erro de número inválido → `payer.wa_invalid` (RN-036).
- Verificação: GET com `hub.verify_token`; POST com `X-Hub-Signature-256` (HMAC do app secret).

## 3. E-mail transacional (Resend ou SES)

> **Estado:** SPI `EmailSender` + adapter `ResendEmailSender` implementados; sem `RESEND_API_KEY`
> o envio degrada para log (dev) — e-mail não é caminho crítico. `TODO(resend-api-key)`: criar
> conta Resend + domínio `mail.cobrazap.com.br` (SPF/DKIM/DMARC) antes do GA.

- Usos no MVP: convite de equipe, relatório mensal do tenant ("seu mês em cobrança"), alertas de sistema (PSP desconectado, número WhatsApp restrito).
- v1.1: fallback de régua para pagadores com opt-out de WhatsApp (RN-033) — exige e-mail no cadastro.
- SPF/DKIM/DMARC no domínio `mail.cobrazap.com.br`; um remetente por produto; supressão automática de bounces.

## 4. Importação de planilha (funcionalidade interna, não integração)

- Formatos: CSV e XLSX (Apache POI). Template oficial com colunas: `nome*, whatsapp*, valor*, dia_vencimento*, plano, cpf, email, inicio, observacoes`.
- Pipeline: upload → parse → normalização (telefone E.164, valores, datas) → validação linha a linha → **simulação** (o que será criado + 1ª cobrança de cada contrato) → confirmação → criação em lote (transação por lote de 500) → relatório final. Rollback em 24h (marca lote e desfaz se nada foi cobrado ainda).

## 5. Matriz de resiliência

| Integração | Falha | Comportamento |
|---|---|---|
| PSP (emissão QR) | timeout/5xx | retry exponencial 3x → passo da régua enviado SEM QR? **Não** — passo adiado 30 min e alerta; nunca enviar cobrança sem meio de pagar |
| PSP (instrução cobr) | janela estourando | alerta crítico + fallback automático p/ régua QR (RN-021) |
| Meta (envio) | rate limit/5xx | fila com backoff; após 6h de falha → alerta tenant (painel) |
| Webhooks (qualquer) | perda | reconciliação diária via polling (RN-040) cobre buracos |
| Redis fora | locks/cache | jobs não rodam concorrentes (fail-safe: lease obrigatório); API segue funcionando |
