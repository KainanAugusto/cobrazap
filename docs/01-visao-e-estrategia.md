# 01 — Visão e Estratégia · CobraZap

## 1. O problema

**Qualquer negócio que recebe pagamentos recorrentes** e hoje cobra na mão ou de forma semiautomática sofre o mesmo ciclo — academia, escola/creche, curso, escola de idiomas/música, clínica, consultório, estética, personal/nutri/psicólogo, coworking, prestador de serviço/provedor, condomínio, associação/clube, igreja e por aí vai. O vertical é acidente; o padrão é o mesmo:

1. **Inadimplência estrutural**: 15–30% dos pagadores atrasam todo mês. O dono só percebe o rombo no fim do mês.
2. **Cobrança manual, constrangedora e cara em tempo**: alguém (o dono, a secretária) manda mensagem um a um — "oi, tudo bem? passando pra lembrar…". Custa **horas por semana**, gera **desgaste emocional** (ninguém gosta de cobrar) e não tem método. **Este é o produto: o cliente compra tempo e tranquilidade de volta — parar de lembrar, parar de constranger — além da receita recuperada.**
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

**Posicionamento (tese central):** O CobraZap é uma **plataforma de automação de cobrança recorrente via WhatsApp** para qualquer empresa que receba pagamentos periódicos e hoje cobra manualmente. Vende **tempo e tranquilidade** (parar de lembrar, parar de constranger) além de recuperação de receita, com implantação em minutos e **sem exigir mudança no processo financeiro do cliente**. É um **produto horizontal com entrada por cunha vertical**: o núcleo (pagador/plano/contrato/cobrança/régua) é agnóstico de segmento; só a *palavra* da cobrança muda (mensalidade/contribuição/taxa/parcela — campo `billing_term`, doc 05), e cada segmento ganha copy/termo próprios sem fork de produto.

> Frase de vitrine: "Um cobrador educado e incansável no WhatsApp + débito automático via Pix. Preço fixo — sem morder % do que você recebe."

**TAM (ordem de grandeza):** o alvo não é "academias" (dezenas de milhares) e sim **empresas com recebimento recorrente que cobram na mão** — centenas de milhares a milhões de estabelecimentos no Brasil. O vertical fitness é a *primeira cunha* de go-to-market (doc 11), não o teto do mercado.

### 2.1 Estratégia de entrada: trial completo + piso grátis permanente

O produto abre com um **trial de 14 dias, tudo liberado e sem cartão** (RN-052): o tenant cadastra/importa pagadores, o motor gera as cobranças, a secretária envia cada mensagem em 2 cliques (`wa.me` click-to-chat, com valor atualizado e Pix copia-e-cola local) e, se quiser, **liga sozinho** as conexões opcionais — Asaas (só API key) para baixa automática e Cloud API para envio automático. Ao fim dos 14 dias, quem não assinou **cai para um piso Grátis permanente** (RN-054): 10 pagadores, envio assistido, Pix estático — o suficiente para nunca parar de operar, insuficiente para um negócio médio rodar sem upgrade. Baixa manual em 1 clique.

**Por que assim (reverse trial):**
1. **Time-to-market**: envio assistido + Pix estático tiram do caminho crítico as duas dependências mais lentas (verificação/templates Meta e homologação PSP) — produto útil no ar em ~6 semanas; nenhuma conexão externa é obrigatória para operar.
2. **Autonomia total**: todo o caminho pago é self-service — conectar Pix = colar 1 API key Asaas (~2 min, sem certificado); WhatsApp automático é opcional. A secretária se vira sozinha, sem ticket de suporte.
3. **Conversão por deadline + piso**: os 14 dias com tudo criam o momento de valor; o piso que aperta (10 pagadores) cria a pressão de upgrade. Melhor que freemium puro (que se contenta com o assistido) e sem perder aquisição.
4. **Aquisição preservada (PLG)**: o piso permanente mantém "comece grátis" verdadeiro — topo do funil (doc 11 §3). CTAs de upgrade nascem do uso (volume de cliques → "isso poderia sair sozinho"; conciliação manual → "com PSP, baixa automática") e do relógio do trial.
5. **Custo marginal ~zero**: assistido não gera mensagem Meta; Pix estático não usa PSP — trial e piso não queimam margem.
6. **Migração sem atrito**: mesma régua, mesmos templates, mesmo motor — o upgrade troca o canal (`assisted` → `automatic`) e liga o PSP, não o produto (RN-038).

## 3. Perfil de cliente ideal (ICP) — produto horizontal, cunha vertical

**Mercado (quem o produto serve):** qualquer empresa que recebe pagamento recorrente e cobra na mão/semiautomática — com mensalidade *líquida* (dívida clara). Serve dezenas de segmentos; o núcleo é o mesmo.

**Cunha de entrada (por quem começar):** para validar disposição a pagar de forma limpa, o go-to-market ataca **uma cunha estreita e homogênea** primeiro (doc 11), não o mercado inteiro. Boa cunha = **dor alta × alcançável × norma de pagamento homogênea**: estúdios (pilates/crossfit), escolas de música/idiomas, cursos livres, clínicas de estética, academias independentes. Verticais estruturalmente diferentes (condomínio com boleto/regra legal; igreja/associação com contribuição voluntária) entram *depois*, com termo (`billing_term`) e copy próprios.

| Atributo | Faixa-alvo (cunha inicial) |
|---|---|
| Segmento | Serviços de mensalidade líquida (fitness/educação/saúde/estética) — 1ª cunha |
| Nº de pagadores ativos | 80–800 |
| Ticket da cobrança | R$ 80–300 |
| Situação atual | Planilha + Pix manual/boleto; ou sistema vertical caro subutilizado |
| Cidade | 20k–500k habitantes (fora do radar dos players grandes) |
| Quem decide | Dono(a); influência forte da secretária/gerente |

**Personas:**
- **Dono(a)** (compra por ROI + tempo): quer o dinheiro em dia sem virar cobrador nem gastar horas.
- **Secretária/gerente** (usa): quer parar de mandar mensagem um a um e ter a lista do dia pronta.
- **Pagador (cliente/aluno/responsável/associado)** (aceita): quer pagar sem pensar — e sem ser humilhado por atraso.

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
4. **No ar em minutos, sem suporte**: importa a planilha e já opera no assistido; conectar o Pix é **colar 1 chave de API do Asaas** (~2 min, sem certificado); o WhatsApp automático é opcional. Autonomia total — o próprio funcionário se configura.
5. **Feito para o balcão**: a tela da secretária é uma lista do dia ("quem vence hoje / quem tá atrasado / quem pagou") — não um internet banking.

## 6. KPIs

| KPI | Definição | Meta MVP | Meta ano 1 |
|---|---|---|---|
| Ativação no trial | tenant com 1ª mensagem assistida enviada ≤48h do cadastro | ≥ 50% | ≥ 65% |
| Retenção no trial | tenant ativo na 2ª semana do trial (usou a lista do dia) | ≥ 50% | ≥ 55% |
| Conversão trial→pago | tenant que assina até 14 dias após o fim do trial (deadline + piso apertando) | ≥ 12% | ≥ 20% |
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
| Dependência de PSP | Média | Alto | Camada `PixProvider` abstrata desde o dia 1; **Asaas é o provider padrão** (API key, self-service), **Efí** opcional avançado — trocar/somar provider é implementar um adapter, não mudar o produto |
| Bloqueio/ban de número WhatsApp | Média | Alto | Cloud API oficial com templates aprovados para toda mensagem de cobrança (doc 07); opt-out honrado; qualidade monitorada |
| Custo por mensagem da Meta subir | Média | Baixo/Médio | Franquia de mensagens no plano + repasse de excedente; e-mail/SMS fallback |
| Cliente confundir CobraZap com "banco" (expectativa de conta/saque) | Alta | Baixo | Mensagem clara: o dinheiro cai NA CONTA DO CLIENTE (PSP dele); nós nunca tocamos no dinheiro — também reduz risco regulatório |
| Regulação do Pix Automático mudar detalhes (prazos/retentativas) | Média | Baixo | Regras parametrizadas (RN-02x), não hard-coded; acompanhar circular BCB |
| Conversão trial→pago baixa (usuário se contenta com o assistido) | Média | Médio | O deadline do trial de 14 dias força a decisão e o piso de 10 pagadores (RN-054) aperta quem importou base real — remove o "grátis bom demais" do freemium; CTAs por gatilho de uso e por tempo (US-0.4); onboarding pago self-service (Asaas) tira a fricção da hora de assinar; revisar limites/prazo com dados no M3 |
| Trial muito curto/longo demais para o ciclo mensal do cliente | Média | Médio | 14 dias mostram ≥1 ciclo de lista do dia; monitorar ativação/conversão e ajustar prazo (parâmetro, não código); extensão pontual no onboarding white-glove |
| Envio manual em volume gerar denúncia/spam no número do tenant | Baixa | Médio | Envio é humano e 1-a-1 (fora do alcance de automação detectável); boas práticas no onboarding (tom, horário, opt-out respeitado manualmente); mensagens educadas por default |

**Decisão estrutural anti-risco:** o CobraZap **não é instituição de pagamento e não custodia dinheiro** — toda liquidação acontece na conta do PSP do próprio cliente (as credenciais são dele). Isso elimina exigência de autorização BCB e o risco de "virar banco sem querer".

## 8. Visão de longo prazo

Ano 1: cobrança recorrente + régua (fitness/educação). Ano 2: negociação assistida por IA ("quer parcelar em 2x?"), emissão de NFS-e via API parceira, relatórios de retenção (churn de aluno), API pública. Ano 3: expansão para novos verticais de mensalidade e suite com AgendaZap/FechaMais (mesmo comprador, login único).
