# 08 — Segurança e LGPD · CobraZap

## 1. Papéis LGPD e enquadramento

| Papel | Quem | Implicação |
|---|---|---|
| **Controlador** | O tenant (academia etc.) — decide cobrar seus alunos | Responsável pela base legal do tratamento (execução de contrato com o aluno) |
| **Operador** | CobraZap — trata dados por conta e ordem do tenant | DPA (acordo de tratamento) anexo aos Termos de Uso; seguir instruções do controlador |
| **Controlador (próprio)** | CobraZap sobre dados dos USUÁRIOS do painel | Política de privacidade própria |

**Bases legais típicas:** execução de contrato (cobrança da mensalidade), legítimo interesse (lembretes de vencimento — documentar LIA), obrigação legal (retenção de registros financeiros ~5 anos).

**Dados pessoais tratados (inventário):** pagador — nome, telefone, CPF (opcional), e-mail (opcional), histórico financeiro, mensagens; usuário do painel — nome, e-mail, telefone, IP. **Não tratamos** dados sensíveis (art. 5º II) — validar que campos livres (notes) não sejam usados para isso (aviso na UI).

## 2. Direitos do titular e retenção

- Fluxos no painel (o tenant executa; nós provemos a ferramenta): exportar dados do pagador (JSON), corrigir, excluir/anonimizar. **Implementado:** `GET /api/v1/payers/{id}/export` (acesso/portabilidade) e `POST /api/v1/payers/{id}/anonymize` — ambos owner/manager, auditados (`audit_log`), com isolamento por tenant (RN-061).
- **Exclusão com conflito de retenção**: histórico de cobrança/pagamento é obrigação legal/contratual → anonimizar o pagador (nome → "Titular removido", telefone/CPF/e-mail/observações apagados, conteúdo das mensagens apagado) mantendo os fatos financeiros (valores/datas). **Implementado** em `PayerAnonymizer` (`payer-anonymize`): scrub de PII + `deleted_at` + opt-out, preservando `charge`/`payment`.
- Retenção default: mensagens 12 meses (config 3–24); dados financeiros 5 anos; logs de acesso 6 meses (Marco Civil).
- Cancelamento do tenant: exportação completa disponível 90 dias (RN-053), depois anonimização/expurgo total agendado.
- Incidente com dado pessoal: comunicar ANPD e titulares em **até 3 dias úteis** (Resolução ANPD); runbook em §6.

## 3. Criptografia e segredos

- **Em trânsito**: TLS 1.2+ em tudo; mTLS apenas quando o tenant usa Efí (exigência daquele PSP); Asaas (padrão) é REST/TLS com API key no header.
- **Em repouso**: disco cifrado na VPS (LUKS) + colunas sensíveis com **AES-256-GCM** aplicado na aplicação: `psp_connection.credentials_enc` (**API key** do Asaas — padrão; ou client secret + P12 do Efí — avançado), `whatsapp_connection.credentials_enc` (token). Chave-mestra via variável de ambiente injetada por SOPS+age (nunca no git, nunca no banco); `cred_key_id` permite rotação (rotina semestral: recifrar com chave nova).
- Senhas: argon2id (parâmetros OWASP); reset por token de uso único 30 min.
- Backups cifrados (age) antes do upload para B2/S3; teste de restore mensal.

## 4. Segurança de aplicação

| Controle | Implementação |
|---|---|
| Isolamento multi-tenant | `tenant_id` do JWT em TODA query (filtro Hibernate + teste de CI que tenta acesso cruzado em cada endpoint) |
| Autorização por papel | anotações por endpoint (RN-060); testes por papel |
| Webhooks | Meta: HMAC `X-Hub-Signature-256`; PSP: token/assinatura do provedor (Asaas) ou mTLS/IP allowlist (Efí) + validação de `txid` conhecido; dedupe por evento |
| Links públicos (`/join/{token}`) | token ≥128 bits aleatórios, expiração, sem enumeração, rate limit por IP, dados mínimos exibidos (primeiro nome + valor) |
| Rate limiting | **Implementado** (`RateLimitFilter`): por IP, janela 1 min — `/api/v1/auth/*` 30/min e `/webhooks/*` 240/min (config `cobrazap.rate-limit.*`), 429 RFC 7807; in-memory (1 VPS; `TODO(multi-instancia)`: Redis). Pendentes: limite por tenant na API autenticada e bloqueio progressivo |
| Injeção/XSS | queries parametrizadas (Panache), sanitização de variáveis de template; **CSP + nosniff + X-Frame-Options DENY + Referrer/Permissions-Policy no nginx** (HSTS comentado até o TLS terminar lá) |
| 2FA | TOTP opcional no MVP, obrigatório para `owner` na v1.1 |
| Dependências | Dependabot + `mvn dependency-check` na CI |
| Idempotência financeira | chaves únicas (doc 05) + `Idempotency-Key` — dupla cobrança/baixa é o pior bug possível |
| Logs | sem PII em log de aplicação (telefone mascarado `+55449****8888`); `audit_log` para toda ação sensível de usuário |

## 5. Segurança do fluxo de dinheiro (específico do domínio)

1. **Nunca custodiar**: liquidação na conta do tenant (ADR-1) — CobraZap não é instituição de pagamento, não faz split, não faz saque.
2. **Valores sempre do PSP**: mensagem de cobrança monta valor a partir do `pix_document` emitido — nunca digitado livre na régua. No canal assistido (RN-039), o valor vem do cálculo do motor (mesmo código) e o BR Code estático é gerado pela biblioteca testada — nunca colado pelo usuário.
3. **Chave Pix estática validada no cadastro (RN-039)**: chave errada = pagamento indo para terceiro. Mitigação: validação de formato (CPF/CNPJ/e-mail/telefone/EVP), confirmação obrigatória com QR de teste ("pague R$ 0,01 para você mesmo e confira o nome do recebedor") no onboarding, e alerta destacado ao alterar a chave (ação auditada em `audit_log`).
4. **Confirmação de baixa só por fonte confiável**: webhook autenticado ou ação manual auditada de usuário com papel ≥ staff.
5. **Alarme de anomalia**: pagamentos > 3× o valor da cobrança, N webhooks inválidos/hora, queda brusca de taxa de entrega WhatsApp → alerta operacional.
6. **Anti-phishing**: página `/join` e QRs sempre sob domínio único `pay.cobrazap.com.br` com visual consistente; orientação ao pagador na própria mensagem ("confira o nome do recebedor no app do seu banco: {{razão social do tenant}}").

## 6. Runbook de incidentes (resumo)

| Cenário | Ação imediata | Comunicação |
|---|---|---|
| Vazamento de dados | revogar credenciais expostas, isolar, snapshot forense | ANPD + tenants afetados ≤3 dias úteis; transparência total |
| Comprometimento de token WhatsApp | invalidar token no Meta BM, regerar, auditar mensagens enviadas | tenant afetado |
| Chave-mestra exposta | rotação emergencial (recifrar tudo), trocar segredos PSP com tenants | conforme impacto |
| Bug de dupla cobrança | kill-switch do sender (flag global), conciliar, devolver via PSP | tenants + pagadores afetados com pedido de desculpa e correção automática |

**Kill-switches operacionais** (flags em `regulatory_params`/config): pausar sender global, pausar instruções Pix Automático, pausar geração de cobranças — testados na homologação.

## 7. Checklist pré-lançamento

- [ ] Pentest básico (OWASP Top 10) executado — pode ser ferramenta automatizada + revisão manual
- [ ] Teste de isolamento multi-tenant na CI verde
- [ ] Termos de Uso + Política de Privacidade + DPA revisados por advogado(a)
- [ ] Runbook de incidente ensaiado 1x
- [ ] Restore de backup ensaiado 1x
- [ ] Kill-switches testados
- [ ] Registro de operações de tratamento (ROPA) escrito
