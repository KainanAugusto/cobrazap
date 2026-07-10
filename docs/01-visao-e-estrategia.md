# 01 — Visão e Estratégia · CobraZap

## 1. O problema

Negócios de mensalidade (academia, escolinha de futebol/idiomas/música, curso, clínica de pilates/estética, studio, coworking, banda larga de clube…) sofrem um ciclo conhecido:

1. **Inadimplência estrutural**: 15–30% dos pagadores atrasam todo mês. O dono só percebe o rombo no fim do mês.
2. **Cobrança manual e constrangedora**: alguém (o dono, a secretária) precisa mandar mensagem um a um — "oi, tudo bem? passando pra lembrar…". É chato, atrasa e não tem método.
3. **Meios de pagamento caros ou frágeis**: cartão recorrente custa 3–6% + antifraude + retenção; boleto custa R$ 2–4 e o cliente esquece; Pix manual depende do cliente lembrar.
4. **Controle em planilha**: quem pagou? quem prometeu? quem tá com desconto? — planilha e memória.

**O que mudou (o timing):** o **Pix Automático** (BCB, operacional 2025/26) permite débito automático via Pix com autorização única do pagador — sem convênio bancário, sem taxa de cartão, com retentativa automática. É a primeira vez que o pequeno negócio brasileiro tem acesso a débito automático de verdade.

## 2. A solução

O CobraZap fecha o ciclo completo de receber mensalidade:

1. **Cadastro simples** de pagadores e planos (ou importa a planilha atual em 10 minutos).
2. **Adesão ao Pix Automático** por link/QR enviado no WhatsApp: o pagador autoriza uma vez no app do banco dele; a mensalidade passa a cair sozinha.
3. **Fallback automático**: quem não aderiu recebe **QR Pix dinâmico** (copia-e-cola) na régua do WhatsApp.
4. **Régua de cobrança configurável**: lembrete D-3, cobrança D0, insistência educada D+1/D+3/D+7, aviso de suspensão D+15 — para automaticamente quando o pagamento cai (webhook em tempo real).
5. **Conciliação automática**: pagou → baixa + recibo no WhatsApp na hora. Painel mostra quem está em dia, atrasado, e a projeção do mês.

**Posicionamento:** "Débito automático via Pix + um cobrador educado e incansável no WhatsApp. Preço fixo mensal — sem morder % da sua mensalidade."

### 2.1 Estratégia de entrada: grátis primeiro (envio assistido)

O produto nasce com um **plano Grátis sem integração nenhuma** (RN-037/039/054): o tenant cadastra/importa pagadores, o motor gera as cobranças, e a secretária envia cada mensagem em 2 cliques — botão que abre o WhatsApp dela com a mensagem pronta (`wa.me` click-to-chat), incluindo valor atualizado e Pix copia-e-cola gerado localmente da chave Pix do tenant. Baixa manual em 1 clique.

**Por que assim:**
1. **Time-to-market**: elimina do caminho crítico as duas dependências mais lentas e arriscadas (verificação/templates Meta e homologação PSP) — produto útil no ar em ~6 semanas.
2. **Validação com comportamento, não opinião**: retenção de uso da lista do dia mede a dor de verdade, antes de investir nas integrações.
3. **Funil PLG**: o Grátis é o topo do funil; os CTAs de upgrade nascem do próprio uso (volume de cliques diários → "isso poderia sair sozinho"; conciliação manual → "com PSP, baixa automática").
4. **Custo marginal ~zero**: sem mensagem Meta, sem PSP — o free tier não queima margem.
5. **Migração sem atrito**: mesma régua, mesmos templates, mesmo motor — upgrade troca o canal (`assisted` → `automatic`), não o produto (RN-038).

**Limites conscientes do Grátis** (RN-054): 30 pagadores / 50 cobranças/mês / 1 usuário — o suficiente para provar valor, insuficiente para uma academia média operar para sempre sem upgrade.

## 3. Perfil de cliente ideal (ICP)

| Atributo | Faixa-alvo |
|---|---|
| Segmentos iniciais (foco) | Academias independentes e escolinhas esportivas/idiomas |
| Nº de pagadores ativos | 80–800 |
| Ticket da mensalidade | R$ 80–300 |
| Situação atual | Planilha + Pix manual/boleto; ou sistema vertical caro subutilizado |
| Cidade | 20k–500k habitantes (fora do radar dos players grandes) |
| Quem decide | Dono(a); influência forte da secretária/gerente |

**Personas:**
- **Dono(a) da academia** (compra por ROI): quer o dinheiro em dia sem virar cobrador.
- **Secretária/gerente** (usa): quer parar de mandar mensagem um a um e ter a lista do dia pronta.
- **Pagador (aluno/responsável)** (aceita): quer pagar sem pensar — e sem ser humilhado por atraso.

## 4. Mercado e concorrência

- Dezenas de milhares de academias/studios no Brasil (2º maior mercado fitness do mundo) + escolinhas, cursos livres, clínicas com plano. TAM amplo; SAM inicial (fitness + escolinhas em cidades médias) estimado em >100k estabelecimentos; meta ano 1 = 100 clientes (irrelevante estatisticamente → espaço de sobra).
- **Concorrentes e por que ganhamos o nicho:**
  - **Asaas / Cora / Efí (direto)**: plataformas financeiras completas; cobram por cobrança/transação e não são "régua WhatsApp-first". Complexas para a secretária. *Nosso ângulo: simplicidade + preço fixo + WhatsApp nativo.*
  - **Vindi / Superlógica**: focadas em empresas maiores/condomínios; tíquete e complexidade altos.
  - **Sistemas verticais (Tecnofit, EVO, etc.)**: sistema completo de gestão — caro, exige migração total. *Nosso ângulo: não troque de sistema; a cobrança a gente resolve.*
  - **Status quo (planilha + Pix manual)**: o concorrente real. *Nosso ângulo: ROI em reais no 1º mês.*
- **Risco de categoria**: PSPs adicionarem régua WhatsApp nativa. Defesa: velocidade, foco vertical (templates e métricas do nicho), marca no segmento e preço fixo (eles vivem de % transação — canibalizaria o modelo deles).

## 5. Proposta de valor e diferenciais

1. **Recebe sozinho**: Pix Automático = mensalidade debitada sem ação do pagador (e sem taxa de cartão).
2. **Cobra por você, com educação**: régua pronta com textos testados (tom configurável), que para na hora que o pagamento cai.
3. **Preço fixo**: sem % sobre a mensalidade do cliente — previsível e barato de justificar.
4. **No ar em 1 dia**: importa planilha, conecta a conta Pix (PSP), pronto.
5. **Feito para o balcão**: a tela da secretária é uma lista do dia ("quem vence hoje / quem tá atrasado / quem pagou") — não um internet banking.

## 6. KPIs

| KPI | Definição | Meta MVP | Meta ano 1 |
|---|---|---|---|
| Ativação (Grátis) | tenant com 1ª mensagem assistida enviada ≤48h do cadastro | ≥ 50% | ≥ 65% |
| Retenção Grátis S2 | tenant free ativo na 2ª semana (usou a lista do dia) | ≥ 50% | ≥ 55% |
| Conversão free→pago | tenant free que vira pagante em ≤90 dias | — | ≥ 8% |
| Ativação | tenant com 1ª cobrança liquidada em ≤7 dias do cadastro | ≥ 60% | ≥ 75% |
| Redução de inadimplência | média (30 dias antes vs 90 dias depois) | ≥ 30% | ≥ 40% |
| Adesão Pix Automático | % pagadores ativos com autorização ativa | ≥ 20% | ≥ 35% |
| Liquidez da régua | % cobranças pagas até D+7 | ≥ 80% | ≥ 88% |
| MRR / clientes | — | 10 pagantes | R$ 18k / 100 |
| Churn mensal | — | — | < 3% |
| NPS | — | — | ≥ 60 |

## 7. Riscos e mitigações

| Risco | Prob. | Impacto | Mitigação |
|---|---|---|---|
| Adoção do Pix Automático pelos pagadores mais lenta que o esperado | Média | Médio | O produto entrega valor já no fallback (QR dinâmico + régua); adesão é upsell de conveniência, não pré-requisito |
| Dependência de 1 PSP (Efí) | Média | Alto | Camada `PixProvider` abstrata desde o dia 1; Asaas como 2º provider homologado até a v1.1 |
| Bloqueio/ban de número WhatsApp | Média | Alto | Cloud API oficial com templates aprovados para toda mensagem de cobrança (doc 07); opt-out honrado; qualidade monitorada |
| Custo por mensagem da Meta subir | Média | Baixo/Médio | Franquia de mensagens no plano + repasse de excedente; e-mail/SMS fallback |
| Cliente confundir CobraZap com "banco" (expectativa de conta/saque) | Alta | Baixo | Mensagem clara: o dinheiro cai NA CONTA DO CLIENTE (PSP dele); nós nunca tocamos no dinheiro — também reduz risco regulatório |
| Regulação do Pix Automático mudar detalhes (prazos/retentativas) | Média | Baixo | Regras parametrizadas (RN-02x), não hard-coded; acompanhar circular BCB |
| Conversão free→pago baixa (usuário se contenta com o assistido) | Média | Médio | Limites do Grátis calibrados (RN-054); CTAs de upgrade por gatilho de uso (US-0.4); a dor de clicar N vezes/dia cresce com a base — o próprio uso vende a automação; revisar limites com dados no M3 |
| Envio manual em volume gerar denúncia/spam no número do tenant | Baixa | Médio | Envio é humano e 1-a-1 (fora do alcance de automação detectável); boas práticas no onboarding (tom, horário, opt-out respeitado manualmente); mensagens educadas por default |

**Decisão estrutural anti-risco:** o CobraZap **não é instituição de pagamento e não custodia dinheiro** — toda liquidação acontece na conta do PSP do próprio cliente (as credenciais são dele). Isso elimina exigência de autorização BCB e o risco de "virar banco sem querer".

## 8. Visão de longo prazo

Ano 1: cobrança recorrente + régua (fitness/educação). Ano 2: negociação assistida por IA ("quer parcelar em 2x?"), emissão de NFS-e via API parceira, relatórios de retenção (churn de aluno), API pública. Ano 3: expansão para novos verticais de mensalidade e suite com AgendaZap/FechaMais (mesmo comprador, login único).
