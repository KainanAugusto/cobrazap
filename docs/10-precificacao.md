# 10 — Precificação · CobraZap

## 1. Princípios

1. **Preço fixo mensal, sem % da mensalidade do cliente** — é O diferencial contra PSPs/plataformas que cobram por transação. Fácil de entender, fácil de defender ("custa menos que 1 mensalidade sua").
2. Métrica de valor = **cobranças emitidas/mês** (proxy do tamanho do negócio; cresce junto com o cliente).
3. Custos variáveis (mensagens Meta) protegidos por fair use com repasse — nunca subsidiar uso anormal.
4. **Trial de 14 dias, tudo liberado, sem cartão** (RN-052) → o cliente experimenta o produto completo (assistido + conexões opcionais self-service); o deadline força a decisão por valor comprovado.
5. **Piso Grátis permanente como topo de funil (PLG)** (RN-054): ao fim do trial, quem não assina cai para um piso permanente (10 pagadores, assistido, Pix estático) — custo marginal ~zero (sem mensagem Meta, sem PSP — RN-037/039). Mantém "comece grátis" verdadeiro para aquisição, mas o piso aperta (um negócio médio não opera com 10 pagadores) → pressão de upgrade sem paywall de feature surpresa. O upgrade é vendido pelo uso + pelo relógio, não por parede.

## 2. Planos (lançamento)

> **Todo cadastro começa no Trial de 14 dias** (RN-052): funcionalidade completa, sem cartão, conexões (Asaas/Cloud API) opcionais e self-service. Ao fim do trial, assina um plano pago **ou** cai para o **Piso Grátis** (coluna abaixo).

| | **Piso Grátis** (pós-trial) | **Essencial** | **Profissional** ⭐ | **Business** |
|---|---|---|---|---|
| Preço mensal | **R$ 0** | **R$ 97** | **R$ 197** | **R$ 397** |
| Anual (2 meses grátis) | — | R$ 970 | R$ 1.970 | R$ 3.970 |
| Cobranças emitidas/mês | até 50 | até 150 | até 400 | até 1.200 |
| Pagadores ativos | **até 10** | ilimitado | ilimitado | ilimitado |
| Usuários | 1 | 2 | 5 | ilimitado |
| Envio da régua | **assistido (2 cliques, wa.me)** | assistido + **automático opcional** | assistido + **automático opcional** | assistido + **automático opcional** |
| Pix | estático local (baixa manual) | Asaas: dinâmico + Automático (baixa auto) | Asaas: dinâmico + Automático (baixa auto) | Asaas: dinâmico + Automático (baixa auto) |
| Régua WhatsApp (fair use 8 msg/cobrança) | textos padrão | padrão | personalizável | personalizável |
| Fila de respostas | — (conversa fica no seu WhatsApp) | ✅ | ✅ | ✅ + SLA suporte |
| Relatórios | painel "hoje" | básico | completo + export | completo + export |
| Multiunidade (v1.1) | — | — | — | ✅ |
| Excedente por cobrança | bloqueia (CTA assinar) | R$ 0,60 | R$ 0,50 | R$ 0,40 |

> **Envio automático e PSP são opcionais mesmo nos planos pagos**: o plano libera o direito de conectar (Asaas em ~2 min por API key; Cloud API por Embedded Signup), mas o tenant opera no assistido até ligar — sem travar na verificação Meta.

**Gatilhos de upgrade/assinatura** (instrumentados — US-0.4): **tempo** ("seu trial termina em X dias"; "você está no piso — assine para crescer"); limite de 10 pagadores do piso; volume de cliques diários ("suas 23 mensagens de hoje poderiam sair sozinhas"); conciliação manual repetida ("com PSP conectado, a baixa é automática e o recibo sai na hora"); pedido de 2º usuário. Meta de conversão trial→pago: **≥12% até 14 dias após o fim do trial** (revisar prazo/limites no M3 com dados de `usage_counter`).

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
| Conversão trial→pago | ≥ 12% (deadline de 14d + piso apertando; onboarding pago self-service reduz fricção) |

## 5. Trajetória de receita (cenário base)

> O deadline do trial concentra a decisão em ~14 dias (vs 90 do freemium antigo) e o piso de 10 pagadores pressiona quem importou base real → conversão maior e mais cedo. A aquisição bruta (cadastros/trials) é a mesma alavanca de antes ("comece grátis").

| Mês | Cadastros/trials (acum.) | Clientes pagos (líq.) | MRR |
|---|---|---|---|
| M1–2 (no ar + beta) | 20–40 | 5 (gratuito beta) | R$ 0 |
| M3 | 60 | 14 | R$ 2,5k |
| M6 | 150 | 42 | R$ 7,6k |
| M9 | 280 | 75 | R$ 13,5k |
| M12 | 450 | 110 | **R$ 19,8k** |

Premissas: ~14–18 pagantes novos/mês a partir do M4 (conversão trial→pago ~12% + vendas diretas, doc 11 §5), churn 3%, beta converte 80%. Cenário pessimista (metade da aquisição): M12 ≈ R$ 10k — ainda paga a operação; decisão de continuar/pivotar no M6 com dados.

## 6. Política de cobrança do SaaS

> **Estado da implementação:** a *mecânica* de plano/consumo está pronta — `PlanCatalog` (fonte única dos planos), `POST /billing/subscribe` (ativa o plano pago → `status=active` + `first_paid_at`; conversão RN-052) e `GET /billing/usage` (consumo do mês, excedente RN-050 contabilizado sem nunca bloquear, aviso a 80%). **Falta a cobrança financeira em si** (dogfooding abaixo): no beta a coleta é manual/externa (Pix enviado, `subscribe` confirma); a automação via Pix Automático da própria CobraZap entra junto da Fase 5 (doc 12).

- Dogfooding total: tenants são cobrados pelo próprio motor (Pix Automático/QR + régua) — a experiência de ser cobrado É demo do produto.
- Inadimplência do tenant: RN-053 (aviso D+7, bloqueio de novas emissões D+15, suspensão D+30).
- Nota fiscal: emissão de NFS-e do SaaS via serviço municipal/emissor (obrigação nossa desde o 1º real; automatizar no M3 com API de emissor — eNotas/Focus).
- Reajuste anual por índice (IGP-M/IPCA) previsto em contrato desde o dia 1.
