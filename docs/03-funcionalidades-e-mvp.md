# 03 — Funcionalidades e MVP · CobraZap

> Épicos (E) → user stories (US) com critérios de aceite (CA). Fases: **Free (MVP-0, semanas 1–6)** — produto gratuito de envio assistido no ar; **MVP pago** (semanas 7–12), **v1.1** (meses 4–6), **v2** (7+).

## Mapa de épicos

| Épico | Nome | Fase |
|---|---|---|
| E0 | Envio assistido: lista do dia + wa.me + Pix estático (plano Grátis) | **Free (MVP-0)** |
| E1 | Conta, onboarding e equipe | Free (MVP-0) |
| E2 | Pagadores, planos e contratos (+ importação) | Free (MVP-0) |
| E3 | Motor de cobrança (geração/estados) | Free (MVP-0) |
| E4 | Pix: QR dinâmico + Pix Automático (PSP) | MVP pago |
| E5 | Régua WhatsApp automática (dunning via Cloud API) | MVP pago |
| E6 | Conciliação, recibos e painel "hoje" | Free (parcial: baixa manual + painel) / MVP pago (webhook + recibo) |
| E7 | Relatórios e dashboard | MVP pago (básico) |
| E8 | Billing do SaaS (planos/trial/franquia) | MVP pago (mínimo) |
| E9 | Fila de respostas com IA (classificar/promessa) | v1.1 |
| E10 | 2º PSP (Asaas), e-mail fallback, multiunidade | v1.1 |
| E11 | NFS-e via API parceira, API pública, relatórios avançados | v2 |
| E12 | Negociação assistida (parcelamento), valor variável | v2 |

---

## E0 — Envio assistido (plano Grátis) — RN-037/038/039/054

> A porta de entrada do produto: a secretária para de redigir mensagem uma a uma HOJE, sem conectar nada — nem PSP, nem WhatsApp API. O upgrade para envio automático é a evolução natural.

- **US-0.1** Como secretária, abro a **lista do dia** e vejo as cobranças que precisam de mensagem (lembrete/vencimento/atraso), cada uma com a mensagem pronta e um botão "Enviar no WhatsApp".
  - CA: botão abre `wa.me/<fone>?text=<mensagem>` em nova aba/app; mensagem contém nome, valor atualizado, vencimento e Pix copia-e-cola; **máximo 2 cliques por envio**; tarefa auto-marcada como enviada ao clicar, com desfazer; 1 tarefa por pagador/dia (agregação RN-032); pagamento baixado remove tarefas pendentes (RN-031).
- **US-0.2** Como gestor, informo minha **chave Pix** nas configurações e toda mensagem sai com **Pix copia-e-cola com o valor exato** (BR Code estático gerado localmente, RN-039).
  - CA: payload EMV validado (CRC16); pré-visualização de QR + copia-e-cola; valor reflete multa/juros quando em atraso (RN-012).
- **US-0.3** Como secretária, dou **baixa em 1 clique** na própria lista quando o pagador manda o comprovante (RN-015).
  - CA: baixa registra meio (`pix`/dinheiro/cartão) e remove tarefas pendentes da cobrança.
- **US-0.4** Como produto, mostro **CTAs de upgrade contextuais**: ao atingir limites do Grátis (RN-054), ao acumular >N tarefas/dia ("isso poderia sair sozinho") e na tela de conciliação ("com PSP conectado, a baixa é automática").
  - CA: CTA nunca bloqueia operação existente; evento de clique rastreado (funil free→pago).

---

## E1 — Conta, onboarding e equipe

- **US-1.1** Como dono, quero criar conta e ser guiado por um checklist para estar cobrando em 1 dia. **Grátis:** informar chave Pix → importar pagadores → testar comigo mesmo → usar a lista do dia. **Pago:** conectar PSP → conectar WhatsApp → configurar régua → testar → ativar envio automático.
  - CA: wizard com progresso persistido; passo "teste comigo" gera tarefa assistida (Grátis) ou envia régua real (pago) para o celular do dono; ativação do envio automático bloqueada até conexão PSP + WhatsApp validadas.
- **US-1.2** Como dono, quero convidar equipe com papéis (RN-060). CA: convite por e-mail/WhatsApp; troca de papel; desativação.
- **US-1.3** Como dono, quero configurar dados do negócio (nome exibido nas mensagens, CNPJ p/ recibo, horário comercial, timezone, tom das mensagens: formal/amigável).

## E2 — Pagadores, planos e contratos

- **US-2.1** Como gestor, quero CRUD de pagadores (nome, WhatsApp, CPF opcional, e-mail opcional, observações, tags).
  - CA: validação/normalização E.164; detecção de duplicado por telefone; merge assistido.
- **US-2.2** Como gestor, quero importar minha planilha (CSV/XLSX) com mapeamento de colunas e pré-visualização, para migrar em minutos.
  - CA: template de planilha baixável; validação linha a linha com relatório de erros; simulação ("serão criados X pagadores, Y contratos, 1ª cobrança em DD/MM"); rollback da importação em até 24h.
- **US-2.3** Como gestor, quero criar planos e vincular contratos com vencimento e valor individual (RN-001..003).
- **US-2.4** Como gestor, quero pausar/cancelar contratos com efeitos claros (RN-004/005). CA: modal mostra exatamente o que acontece com cobranças futuras/abertas.

## E3 — Motor de cobrança

- **US-3.1** Como sistema, gero cobranças D-`lead_days` (RN-010/011), idempotente, com log por execução.
  - CA: reexecução do job não duplica; contrato criado depois do corte gera cobrança imediata do ciclo corrente se aplicável.
- **US-3.2** Como gestor, quero lançar acréscimo/desconto avulso antes da emissão (RN-011) e cobrança avulsa fora do ciclo (ex.: taxa de matrícula).
- **US-3.3** Como sistema, aplico multa/juros e desconto pontualidade conforme config (RN-012/013), com memória de cálculo visível no detalhe da cobrança.
- **US-3.4** Como gestor, quero baixar manualmente (dinheiro/cartão) e cancelar cobrança com motivo (RN-015). CA: tudo auditado em `charge_event`.

## E4 — Pix (PSP)

- **US-4.1** Como sistema, emito QR dinâmico (copia-e-cola) por cobrança no momento do 1º passo da régua, com expiração no fim do ciclo.
  - CA: reemissão automática com valor atualizado após vencimento (RN-012); txid rastreável.
- **US-4.2** Como gestor, quero enviar convite de adesão ao Pix Automático (individual ou em lote), acompanhar status (pendente/ativa/recusada/cancelada) (RN-020/026).
  - CA: tela "Adesões" com funil (convidados → autorizados); reenvio com limites.
- **US-4.3** Como sistema, envio instrução de cobrança recorrente na janela regulatória e trato retentativas/fracasso com fallback (RN-021/023).
  - CA: simulação em sandbox do PSP cobrindo: sucesso, saldo insuficiente com retentativa, cancelamento de autorização.
- **US-4.4** Como sistema, processo webhooks do PSP com verificação de origem, idempotência e reconciliação diária (RN-040). CA: replay de webhook não duplica baixa; cobrança paga "por fora" (QR de outra origem) é detectada na reconciliação.

## E5 — Régua WhatsApp

- **US-5.1** Como gestor, quero régua default pronta e editável (passos, offsets, textos com variáveis, on/off) com preview no meu celular (RN-030).
- **US-5.2** Como sistema, agendo/envio passos respeitando janela, feriados, agregação por pagador e parada por pagamento (RN-031/032). CA: teste da corrida pagamento×envio (RN-031) automatizado.
- **US-5.3** Como pagador, recebo mensagens com Pix copia-e-cola tocável e consigo responder; "PARAR" me tira do canal (RN-033).
- **US-5.4** Como atendente, vejo a fila de respostas dos pagadores e marco: "já pagou" (link p/ baixa), "promessa" (data — RN-035), "outro" (RN-034).
- **US-5.5** Como gestor, vejo por cobrança a linha do tempo completa (mensagens enviadas/entregues/lidas, QRs emitidos, eventos de pagamento).

## E6 — Conciliação, recibos e painel "hoje"

- **US-6.1** Como sistema, baixo cobrança em ≤60s do webhook e envio recibo template (RN-040/043).
- **US-6.2** Como secretária, abro o sistema e vejo o painel "hoje": vencem hoje, atrasados (com dias), pagos hoje, respostas pendentes, adesões novas (RN-044).
  - CA: ações em 1 clique a partir da lista (reenviar cobrança, baixar, registrar promessa).
- **US-6.3** Como gestor, trato pagamento parcial/duplicado/estorno conforme RN-041/042, com fila "atenção" para casos anormais.

## E7 — Relatórios (MVP básico)

- **US-7.1** Dashboard mensal: previsto × recebido × em atraso (R$ e %), inadimplência por faixa de atraso, evolução 6 meses, ranking de atrasados crônicos.
- **US-7.2** Exportação CSV de cobranças/pagamentos por período (contabilidade).
- **US-7.3** Widget "quanto o CobraZap já recuperou": R$ pagos após passos de atraso da régua (argumento de renovação — aparece no dashboard e no e-mail mensal).

## E8 — Billing do SaaS (mínimo)

- **US-8.1** Trial 14d → escolha de plano → cobrança via… o próprio motor (dogfooding: tenant CobraZap interno cobra os tenants). CA: medição de franquia (RN-050/051) com tela de consumo.

---

## Corte por fase

### Fase Free (MVP-0 — semanas 1–6, produto gratuito no ar)

**Entra:** conta + onboarding enxuto (sem conexão PSP/WhatsApp); pagadores/planos/contratos; importação CSV/XLSX com simulação; motor de cobrança completo (geração idempotente, estados, multa/juros, pontualidade, avulsa — todo o E3, é o mesmo código do pago); **lista do dia com envio assistido wa.me** (E0); Pix estático local com valor; baixa manual; painel "hoje" simplificado; limites do plano Grátis (RN-054); auditoria de eventos.

**Fora do Free (consciente):** qualquer integração externa (PSP, Meta, e-mail); conciliação automática; recibo automático; dashboard mensal; fila de respostas (a conversa acontece no WhatsApp do tenant).

**Critério de pronto do Free:** 10 tenants reais operando; tempo mediano cadastro→1ª mensagem enviada ≤ 30 min; ≥50% dos tenants ativos na 2ª semana (retenção de uso da lista do dia).

### MVP pago (semanas 7–12)

**Entra:** Efí como PSP (QR dinâmico + Pix Automático + webhooks); régua WhatsApp **automática** via Cloud API oficial com templates (5 templates aprovados); conciliação automática + recibos; fila de respostas manual; dashboard básico + export; billing próprio com trial; migração assistido→automático sem retrabalho (RN-038).

**Fora do MVP (consciente):** IA na fila de respostas; Asaas como 2º PSP; e-mail/SMS fallback; multiunidade; NFS-e; API pública; app mobile (web responsivo resolve); parcelamento/negociação; valor variável no Pix Automático.

**Critério de pronto do MVP pago:** 5 tenants beta com: importação feita sem suporte além do onboarding; ≥1 ciclo mensal completo processado; redução de inadimplência medida ≥20% já no 1º ciclo; zero incidentes de mensagem pós-pagamento (RN-031) e zero baixa duplicada (RN-040); ≥2 upgrades orgânicos vindos do plano Grátis.
