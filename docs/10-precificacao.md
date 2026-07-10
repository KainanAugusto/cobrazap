# 10 — Precificação · CobraZap

## 1. Princípios

1. **Preço fixo mensal, sem % da mensalidade do cliente** — é O diferencial contra PSPs/plataformas que cobram por transação. Fácil de entender, fácil de defender ("custa menos que 1 mensalidade sua").
2. Métrica de valor = **cobranças emitidas/mês** (proxy do tamanho do negócio; cresce junto com o cliente).
3. Custos variáveis (mensagens Meta) protegidos por fair use com repasse — nunca subsidiar uso anormal.
4. Trial 14 dias sem cartão + onboarding assistido → conversão por valor comprovado no 1º ciclo.
5. **Plano Grátis permanente como topo de funil (PLG)**: custo marginal ~zero (sem mensagem Meta, sem PSP — RN-037/039), limites que provam valor mas não sustentam operação de academia média (RN-054). O upgrade é vendido pelo próprio uso, não por paywall de feature surpresa.

## 2. Planos (lançamento)

| | **Grátis** | **Essencial** | **Profissional** ⭐ | **Business** |
|---|---|---|---|---|
| Preço mensal | **R$ 0** | **R$ 97** | **R$ 197** | **R$ 397** |
| Anual (2 meses grátis) | — | R$ 970 | R$ 1.970 | R$ 3.970 |
| Cobranças emitidas/mês | até 50 | até 150 | até 400 | até 1.200 |
| Pagadores ativos | até 30 | ilimitado | ilimitado | ilimitado |
| Usuários | 1 | 2 | 5 | ilimitado |
| Envio da régua | **assistido (2 cliques, wa.me)** | automático | automático | automático |
| Pix | estático local (baixa manual) | Automático + QR dinâmico | Automático + QR dinâmico | Automático + QR dinâmico |
| Régua WhatsApp (fair use 8 msg/cobrança) | textos padrão | padrão | personalizável | personalizável |
| Fila de respostas | — (conversa fica no seu WhatsApp) | ✅ | ✅ | ✅ + SLA suporte |
| Relatórios | painel "hoje" | básico | completo + export | completo + export |
| Multiunidade (v1.1) | — | — | — | ✅ |
| Excedente por cobrança | bloqueia (CTA upgrade) | R$ 0,60 | R$ 0,50 | R$ 0,40 |

**Gatilhos de upgrade do Grátis** (instrumentados — US-0.4): limite de pagadores/cobranças; volume de cliques diários ("suas 23 mensagens de hoje poderiam sair sozinhas"); conciliação manual repetida ("com PSP conectado, a baixa é automática e o recibo sai na hora"); pedido de 2º usuário. Meta de conversão free→pago: **≥8% em 90 dias** (revisar limites do Grátis no M3 com dados de `usage_counter`).

**Racional de ancoragem:** academia de 300 alunos com 20% de atraso deixa de receber ~R$ 7–9k/mês em dia. Reduzir 40% do atraso "paga" o plano Profissional ~15–20x. Script de venda usa a calculadora de ROI (doc 11 §4).

**Regras:** upgrade imediato pro-rata; downgrade no ciclo seguinte; excedente faturado no mês seguinte; desconto de parceiro (doc 11): 20% recorrente para o parceiro, nunca desconto de tabela público (protege percepção de valor).

## 3. Custos variáveis por cliente (premissas jul/2026)

| Item | Premissa | Custo/cliente/mês (Profissional, ~300 cobranças) |
|---|---|---|
| Mensagens Meta (utility) | ~5 msg/cobrança × R$ 0,06 | ~R$ 90 → **coberto pelo fair use?** Não — ver nota |
| Infra rateada | doc 04 §5 | ~R$ 8 |
| E-mail | Resend free tier → ~R$ 0 | ~R$ 2 |

> **Nota crítica de margem:** o custo Meta é o único variável relevante. Cenário conservador (R$ 0,06/msg, 5 msgs/cobrança): plano Profissional custa ~R$ 100 de mensagens → margem bruta ~45–50%. Cenário realista (adesão Pix Automático crescente reduz passos de régua; ~3 msgs/cobrança média): ~R$ 55 → margem ~65%. **Alavancas se o custo apertar:** (a) subir fair use para repasse mais cedo; (b) incentivar Pix Automático (menos mensagens); (c) mensagens de lembrete via e-mail para quem tem e-mail. Recalcular mensalmente com `usage_counter` real — decisão de reprecificar no mês 4.

## 4. Unit economics (metas)

| Métrica | Premissa/meta |
|---|---|
| ARPU | R$ 180 (mix 40/45/15 dos planos) |
| Margem bruta | ≥ 60% (ver nota acima) |
| CAC blended | ≤ R$ 350 (canais doc 11) |
| Churn mensal | ≤ 3% → vida média ~33 meses |
| LTV (bruto) | R$ 180 × 33 × 60% ≈ **R$ 3.560** |
| LTV/CAC | ≥ 10 |
| Payback de CAC | ≤ 2 meses |

## 5. Trajetória de receita (cenário base)

| Mês | Tenants free (acum.) | Clientes pagos (líq.) | MRR |
|---|---|---|---|
| M1–2 (Free no ar + beta) | 20–40 | 5 (gratuito beta) | R$ 0 |
| M3 | 60 | 12 | R$ 2,1k |
| M6 | 150 | 35 | R$ 6,3k |
| M9 | 280 | 65 | R$ 11,7k |
| M12 | 450 | 100 | **R$ 18k** |

Premissas: 12–15 pagantes novos/mês a partir do M4 (mix: conversão free→pago ~8% + vendas diretas, doc 11 §5), churn 3%, beta converte 80%. Cenário pessimista (metade da aquisição): M12 ≈ R$ 9k — ainda paga a operação; decisão de continuar/pivotar no M6 com dados.

## 6. Política de cobrança do SaaS

- Dogfooding total: tenants são cobrados pelo próprio motor (Pix Automático/QR + régua) — a experiência de ser cobrado É demo do produto.
- Inadimplência do tenant: RN-053 (aviso D+7, bloqueio de novas emissões D+15, suspensão D+30).
- Nota fiscal: emissão de NFS-e do SaaS via serviço municipal/emissor (obrigação nossa desde o 1º real; automatizar no M3 com API de emissor — eNotas/Focus).
- Reajuste anual por índice (IGP-M/IPCA) previsto em contrato desde o dia 1.
