# 07 — Integrações · CobraZap

> Apenas **APIs de funcionalidade** — nenhuma integração com sistema do cliente. Três integrações: PSP Pix (Efí), WhatsApp (Meta Cloud API) e e-mail transacional. O **plano Grátis não usa nenhuma delas** (§0) — todas as integrações são exclusivas dos planos pagos.

## 0. Canal assistido — click-to-chat wa.me (plano Grátis, sem integração)

O envio assistido (RN-037/038) usa o esquema público **click-to-chat** do WhatsApp — não é API, não requer credencial, aprovação nem custo:

- **Formato**: `https://wa.me/<número E.164 sem '+'>?text=<mensagem URL-encoded>` (UTF-8, `encodeURIComponent`). Abre o app (mobile) ou WhatsApp Web (desktop) com a conversa e o texto pré-preenchidos; **quem aperta enviar é o humano**, do número dele.
- **Limites práticos**: manter a mensagem ≤ ~1.500 caracteres úteis (URLs muito longas degradam em alguns navegadores/Android); emojis e quebras de linha (`%0A`) funcionam; o BR Code copia-e-cola (~230 chars) cabe com folga.
- **Sem retorno de status**: não há confirmação de envio/entrega — o registro é o clique (RN-038), com desfazer. Limitação exibida na UI.
- **Boas práticas anti-bloqueio** (onboarding): envio 1-a-1 humano não é automação perante o WhatsApp, mas número que recebe muitas denúncias pode ser restringido — orientar tom educado (templates default), horário comercial (janela sugerida, RN-032) e respeitar pedido de parada manualmente (a UI marca o pagador com opt-out, RN-033).

### 0.1 Pix BR Code estático com valor (RN-039)

Gerado **localmente** (sem PSP) conforme o padrão EMV®/BCB de QR estático: chave Pix do tenant + valor + nome/cidade do recebedor + `txid` livre (até 25 chars, usado apenas como referência visual) + CRC16-CCITT. Biblioteca própria pequena (~200 linhas) com property tests contra vetores conhecidos.

**Trade-offs aceitos** (vs QR dinâmico de PSP): não expira, não notifica pagamento (conciliação manual, RN-015) e o `txid` do estático não é conciliável via API. É exatamente o gatilho de upgrade: PSP conectado → QR dinâmico + baixa automática assumem sem mudança de fluxo.

## 1. PSP Pix — Efí (principal)

### 1.1 Modelo de conexão
- **A conta é do tenant** (decisão ADR-1): cada cliente cria/usa a própria conta Efí; o CobraZap opera com as credenciais dele (aplicação Pix: `client_id`, `client_secret`, certificado P12/mTLS). Dinheiro cai direto na conta do cliente — nós nunca custodiamos.
- Onboarding assistido: passo a passo com prints para o cliente criar a aplicação no painel Efí e colar as credenciais (15 min, uma vez). Roteiro faz parte do wizard (US-1.1).
- Credenciais cifradas AES-256-GCM (doc 08 §3); um `PixProvider` instanciado por tenant com pool de tokens OAuth (cache até expirar).

### 1.2 APIs usadas (API Pix Efí)
| Recurso | Endpoints | Uso no CobraZap |
|---|---|---|
| OAuth | `POST /oauth/token` (mTLS) | token por tenant, cache/refresh |
| Cobrança imediata/dinâmica | `PUT/GET /v2/cob/{txid}` | QR dinâmico da régua (copia-e-cola = `brcode`) |
| **Pix Automático — recorrência** | `POST/GET/PATCH /v2/rec` (+ localização p/ QR/link de adesão) | criar recorrência (valor fixo, periodicidade mensal), obter artefato de adesão, cancelar |
| **Pix Automático — cobrança recorrente** | `POST/GET /v2/cobr` (+ retentativa) | instrução de débito do ciclo (RN-021), consultar resultado, solicitar retentativa (RN-023) |
| Webhook | `PUT /v2/webhook/{chave}` + endpoints de webhook rec/cobr | registrar URLs de notificação por tenant |
| Devoluções | `PUT /v2/pix/{e2eid}/devolucao/{id}` | devolução de pagamento a maior (ação manual do tenant, RN-041) |

> Nomes/formatos exatos conforme doc oficial Efí vigente na implementação; o adapter `EfiPixProvider` encapsula tudo atrás da SPI `PixProvider` (`createDynamicQr`, `createRecurrence`, `getJoinArtifact`, `sendRecurringInstruction`, `requestRetry`, `cancelRecurrence`, `fetchDocStatus`, `registerWebhooks`).

### 1.3 Ciclos de estado (mapeamento PSP → domínio)
- Recorrência (`rec`): criada → aguardando aprovação → **aprovada** (`pix_authorization.active`) / rejeitada / cancelada (→ `revoked`, RN-024).
- Cobrança recorrente (`cobr`): agendada → liquidada (**payment + paid**) / não paga (tentativa n) → retentativa (max regulatório) → falha final (→ `overdue` + fallback régua).
- QR dinâmico (`cob`): ativa → concluída (payment) / removida/expirada (→ reemissão se ainda cobrável).

### 1.4 Sandbox e homologação
- Ambiente de homologação Efí para todo o desenvolvimento; roteiro de homologação (doc 09 §5) cobre: liquidação, retentativa, revogação, devolução, webhook duplicado, webhook fora de ordem.
- **Fallback Asaas (v1.1)**: API REST mais simples (sem mTLS, cobra por cobrança), suporta Pix Automático; segunda implementação da SPI valida a abstração.

## 2. WhatsApp — Meta Cloud API (oficial)

### 2.1 Por que oficial (e não Evolution) neste produto
Mensagem de cobrança é notificação **iniciada pela empresa** → exige **template aprovado** (categoria *utility*) e número com boa reputação. API não-oficial arrisca ban do número do cliente — inaceitável num produto cuja entrega É a mensagem. Evolution API fica só para ambiente de dev (sem custo por mensagem).

### 2.2 Modelo de conexão
- **Tech Provider da Meta**: CobraZap registra app no Meta Business, passa verificação de negócio e implementa **Embedded Signup** — o tenant conecta o número dele (novo ou existente) em um fluxo OAuth dentro do nosso painel; mensagens saem do número DO TENANT.
- MVP pragmático (primeiros ~10 tenants): onboarding manual guiado (criar WABA no Business Manager do tenant + token de sistema) enquanto o Embedded Signup é aprovado.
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

- Usos no MVP: convite de equipe, relatório mensal do tenant ("seu mês em cobrança"), alertas de sistema (PSP desconectado, número WhatsApp restrito).
- v1.1: fallback de régua para pagadores com opt-out de WhatsApp (RN-033) — exige e-mail no cadastro.
- SPF/DKIM/DMARC no domínio `mail.cobrazap.com.br`; um remetente por produto; supressão automática de bounces.

## 4. Importação de planilha (funcionalidade interna, não integração)

- Formatos: CSV e XLSX (Apache POI). Template oficial com colunas: `nome*, whatsapp*, valor*, dia_vencimento*, plano, cpf, email, inicio, observacoes`.
- Pipeline: upload → parse → normalização (telefone E.164, valores, datas) → validação linha a linha → **simulação** (o que será criado + 1ª cobrança de cada contrato) → confirmação → criação em lote (transação por lote de 500) → relatório final. Rollback em 24h (marca lote e desfaz se nada foi cobrado ainda).

## 5. Matriz de resiliência

| Integração | Falha | Comportamento |
|---|---|---|
| Efí (emissão QR) | timeout/5xx | retry exponencial 3x → passo da régua enviado SEM QR? **Não** — passo adiado 30 min e alerta; nunca enviar cobrança sem meio de pagar |
| Efí (instrução cobr) | janela estourando | alerta crítico + fallback automático p/ régua QR (RN-021) |
| Meta (envio) | rate limit/5xx | fila com backoff; após 6h de falha → alerta tenant (painel) |
| Webhooks (qualquer) | perda | reconciliação diária via polling (RN-040) cobre buracos |
| Redis fora | locks/cache | jobs não rodam concorrentes (fail-safe: lease obrigatório); API segue funcionando |
