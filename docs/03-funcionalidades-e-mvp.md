# 03 — Funcionalidades e MVP · CobraZap

> Épicos (E) → user stories (US) com critérios de aceite (CA). Fases: **Trial+Piso (MVP-0, semanas 1–6)** — trial de 14 dias com envio assistido no ar + piso Grátis permanente (RN-052/054); **MVP pago** (semanas 7–12), **v1.1** (meses 4–6), **v2** (7+).

## Mapa de épicos

| Épico | Nome | Fase |
|---|---|---|
| E0 | Envio assistido: lista do dia + wa.me + Pix estático (trial + piso Grátis) | **Trial+Piso (MVP-0)** |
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

## E0 — Envio assistido (trial + piso Grátis) — RN-037/038/039/052/054

> A porta de entrada do produto: a secretária para de redigir mensagem uma a uma HOJE, sem conectar nada — nem PSP, nem WhatsApp API. Vale no trial (14 dias, tudo liberado) e permanece no piso Grátis. O upgrade para envio automático é a evolução natural, opcional e self-service.

- **US-0.1** Como secretária, abro a **lista do dia** e vejo as cobranças que precisam de mensagem (lembrete/vencimento/atraso), cada uma com a mensagem pronta e um botão "Enviar no WhatsApp".
  - CA: botão abre `wa.me/<fone>?text=<mensagem>` em nova aba/app; mensagem contém nome, valor atualizado, vencimento e Pix copia-e-cola; **máximo 2 cliques por envio**; tarefa auto-marcada como enviada ao clicar, com desfazer; 1 tarefa por pagador/dia (agregação RN-032); pagamento baixado remove tarefas pendentes (RN-031).
- **US-0.2** Como gestor, informo minha **chave Pix** nas configurações e toda mensagem sai com **Pix copia-e-cola com o valor exato** (BR Code estático gerado localmente, RN-039).
  - CA: payload EMV validado (CRC16); pré-visualização de QR + copia-e-cola; valor reflete multa/juros quando em atraso (RN-012).
- **US-0.3** Como secretária, dou **baixa em 1 clique** na própria lista quando o pagador manda o comprovante (RN-015).
  - CA: baixa registra meio (`pix`/dinheiro/cartão) e remove tarefas pendentes da cobrança.
- **US-0.4** Como produto, mostro **CTAs de upgrade contextuais**: por **tempo** ("seu trial termina em X dias" e, ao expirar, "você está no piso Grátis — assine para voltar a crescer"), ao atingir o limite do piso (RN-054), ao acumular >N tarefas/dia ("isso poderia sair sozinho") e na tela de conciliação ("com PSP conectado, a baixa é automática").
  - CA: badge de dias restantes do trial sempre visível; CTA nunca bloqueia operação existente; evento de clique/exibição rastreado (funil trial→pago).

---

## E1 — Conta, onboarding e equipe

- **US-1.1** Como dono, quero criar conta e ser guiado por um checklist para estar cobrando em minutos, **sozinho, sem suporte**. **Base (trial e piso):** informar chave Pix → importar pagadores → testar comigo mesmo → usar a lista do dia. **Power-ups opcionais (self-service, a qualquer momento):** conectar Pix = **colar a API key do Asaas** (~2 min, sem certificado) → liga QR dinâmico + baixa automática; conectar WhatsApp (Cloud API / Embedded Signup) → liga o envio automático da régua.
  - CA: wizard com progresso persistido; passo "teste comigo" gera tarefa assistida ou envia régua real (se automático já ligado) para o celular do dono; **operar não depende de nenhuma conexão** — só o envio automático exige Cloud API validada e a baixa automática exige PSP validado; cada conexão é um passo isolado, pulável, com validação na hora (health check).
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

## E4 — Pix (PSP) — *conexão opcional, self-service*

> PSP padrão = **Asaas** (só API key, sem mTLS); **Efí** opcional avançado. Enquanto não há PSP conectado, o Pix estático local (RN-039) já cobre a operação — conectar é upgrade, não pré-requisito.

- **US-4.1** Como sistema, emito QR dinâmico (copia-e-cola) por cobrança no momento do 1º passo da régua, com expiração no fim do ciclo.
  - CA: reemissão automática com valor atualizado após vencimento (RN-012); txid rastreável.
- **US-4.2** Como gestor, quero enviar convite de adesão ao Pix Automático (individual ou em lote), acompanhar status (pendente/ativa/recusada/cancelada) (RN-020/026).
  - CA: tela "Adesões" com funil (convidados → autorizados); reenvio com limites.
- **US-4.3** Como sistema, envio instrução de cobrança recorrente na janela regulatória e trato retentativas/fracasso com fallback (RN-021/023).
  - CA: simulação em sandbox do PSP cobrindo: sucesso, saldo insuficiente com retentativa, cancelamento de autorização.
- **US-4.4** Como sistema, processo webhooks do PSP com verificação de origem, idempotência e reconciliação diária (RN-040). CA: replay de webhook não duplica baixa; cobrança paga "por fora" (QR de outra origem) é detectada na reconciliação.

## E5 — Régua WhatsApp — *automático é opcional; assistido é o default*

> Todo plano opera no envio assistido (E0) por default. Conectar a Cloud API (Embedded Signup) liga o envio **automático** da régua — é um power-up opcional, não trava a operação na verificação de negócio da Meta.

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

- **US-8.1** Trial 14d (RN-052) → ao expirar, **assinar um plano pago** (cobrança via o próprio motor — dogfooding) **ou cair no piso Grátis permanente** (RN-054); não é escolha obrigatória para continuar existindo. CA: badge de dias restantes; transição automática `trial`→piso na expiração sem assinatura; medição de franquia (RN-050/051) com tela de consumo nos planos pagos.

---

## Corte por fase

### Fase Trial+Piso (MVP-0 — semanas 1–6, no ar)

**Entra:** conta + onboarding enxuto (nenhuma conexão externa obrigatória); trial de 14 dias + piso Grátis permanente (RN-052/054) com badge de dias restantes; pagadores/planos/contratos; importação CSV/XLSX com simulação; motor de cobrança completo (geração idempotente, estados, multa/juros, pontualidade, avulsa — todo o E3, é o mesmo código do pago); **lista do dia com envio assistido wa.me** (E0); Pix estático local com valor; baixa manual; painel "hoje" simplificado; limites do piso (RN-054); auditoria de eventos.

**Fora desta fase (consciente):** qualquer integração externa (PSP, Meta, e-mail); conciliação automática; recibo automático; dashboard mensal; fila de respostas (a conversa acontece no WhatsApp do tenant).

**Critério de pronto:** 10 tenants reais operando; tempo mediano cadastro→1ª mensagem enviada ≤ 30 min; ≥50% dos tenants ativos na 2ª semana do trial (retenção de uso da lista do dia).

### MVP pago (semanas 7–12)

**Entra:** **Asaas como PSP padrão** (QR dinâmico + Pix Automático + webhooks, conexão self-service por API key); régua WhatsApp **automática** via Cloud API oficial com templates (5 templates aprovados) — **opcional** por tenant; conciliação automática + recibos; fila de respostas manual; dashboard básico + export; billing próprio com trial (RN-052); migração assistido→automático sem retrabalho (RN-038).

**Fora do MVP (consciente):** IA na fila de respostas; **Efí** como 2º PSP (opção avançada mTLS); e-mail/SMS fallback; multiunidade; NFS-e; API pública; app mobile (web responsivo resolve); parcelamento/negociação; valor variável no Pix Automático.

**Critério de pronto do MVP pago:** 5 tenants beta com: importação e conexão de PSP feitas **sem suporte** (self-service Asaas); ≥1 ciclo mensal completo processado; redução de inadimplência medida ≥20% já no 1º ciclo; zero incidentes de mensagem pós-pagamento (RN-031) e zero baixa duplicada (RN-040); ≥2 conversões orgânicas de trial→pago.
