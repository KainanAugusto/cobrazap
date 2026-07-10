# 02 — Regras de Negócio · CobraZap

> Regras numeradas (RN-xxx) que o código DEVE implementar; cada RN vira teste automatizado.
> Convenções: "tenant" = o negócio (academia etc.); "pagador" = aluno/cliente final; "contrato" = assinatura de um plano por um pagador; "cobrança" = uma parcela mensal concreta.

## A. Planos e contratos

- **RN-001** — Plano define: nome, valor base, periodicidade (MVP: mensal; v1.1: semanal/trimestral/anual), regras de multa/juros/desconto default. Contrato pode sobrescrever valor (desconto individual) e dia de vencimento.
- **RN-002** — Contrato tem: pagador, plano, valor efetivo, dia de vencimento (1–28), data de início, modo de cobrança (`auto` = Pix Automático quando houver autorização ativa, senão régua manual; `manual` = só régua), status (`active`, `paused`, `canceled`).
- **RN-003** — Pró-rata na adesão é opcional por tenant: 1ª cobrança proporcional do início até o 1º vencimento, ou 1ª cobrança cheia no ato. Default: cheia no ato.
- **RN-004** — Pausa de contrato (férias/trancamento): não gera novas cobranças enquanto pausado; cobranças já emitidas permanecem. Retomada reativa o ciclo no próximo vencimento.
- **RN-005** — Cancelamento de contrato: cancela cobranças futuras não emitidas; cobranças em aberto permanecem cobráveis até quitação ou baixa manual (write-off) pelo tenant. Se houver autorização Pix Automático ativa, solicitar cancelamento da recorrência no PSP.
- **RN-006** — Reajuste de valor: manual pelo tenant (individual ou em lote por plano), aplicado a partir do próximo ciclo NÃO emitido. Com Pix Automático de valor fixo, reajuste exige atualização/recriação da recorrência conforme regras do PSP — o sistema orquestra e informa o pagador com antecedência mínima de 30 dias (mensagem template).

## B. Geração de cobranças (motor)

- **RN-010** — Job diário (por timezone do tenant) gera cobranças com antecedência `lead_days` (default 10 dias antes do vencimento) para todos os contratos ativos. Idempotente: 1 cobrança por contrato+competência (chave única `contract_id + competence_month`).
- **RN-011** — Cobrança nasce `scheduled` com: valor, vencimento, competência, modo. Valores: base do contrato + ajustes pontuais (acréscimo/desconto avulso lançado antes da emissão).
- **RN-012** — Multa e juros pós-vencimento, configuráveis por tenant e limitados por lei: multa ≤ 2%, juros de mora ≤ 1% a.m. (pro rata die). Ao atrasar, o QR dinâmico é reemitido com valor atualizado (PSP calcula via `cobv` com juros/multa, ou reemissão de `cob` com valor recalculado — decisão no doc 07).
- **RN-013** — Desconto pontualidade opcional: valor menor até D0 (ex.: R$ 89 até o vencimento, R$ 99 depois). Implementação: valor cheio com desconto exibido — o QR até D0 sai com valor com desconto.
- **RN-014** — Estados da cobrança: `scheduled → issued → (paid | overdue) → paid_late | written_off | canceled`. Toda transição registrada em `charge_event` com origem (webhook, job, ação manual).
- **RN-015** — Baixa manual (dinheiro/cartão na recepção): tenant marca como paga com meio e observação; régua para; recibo enviado igual.

## C. Pix Automático (recorrência)

> Termos BCB: **recorrência** (autorização do pagador) e **cobrança recorrente** (instrução de débito de cada ciclo). Parâmetros regulatórios ficam em configuração versionada (`pix_auto_params`), nunca hard-coded (RN-090).

- **RN-020** — Convite de adesão: enviado por WhatsApp com link/QR da recorrência (jornada sem pagamento imediato) ou embutido na 1ª cobrança (jornada QR composto, quando suportado pelo PSP). Reenvio manual e lembrete automático 1x após 7 dias sem resposta (máx. 2 convites/mês por pagador).
- **RN-021** — Autorização ativa → contratos em modo `auto`: o sistema envia a **instrução de cobrança ao PSP até D-2 úteis** do vencimento (janela regulatória; parâmetro configurável). Falha no envio → alerta interno + fallback régua (RN-030) sem intervenção.
- **RN-022** — Pagador é notificado pelo banco dele (obrigação do arranjo) — e o CobraZap reforça com template próprio D-3 ("sua mensalidade será debitada dia X").
- **RN-023** — Retentativas de débito (se habilitadas na autorização): seguir parâmetros vigentes do arranjo (referência jul/2026: até 3 tentativas dentro de 7 dias corridos do vencimento — **confirmar na doc do PSP**). Esgotadas → cobrança vira `overdue` e entra na régua de atraso com QR dinâmico.
- **RN-024** — Cancelamento da autorização pelo pagador (a qualquer momento, no app do banco): webhook do PSP → marcar autorização `revoked`, mover contratos para modo `manual`, notificar tenant no painel e pagador via template ("seu débito automático foi cancelado; as próximas cobranças chegarão por aqui").
- **RN-025** — Valor da recorrência: MVP usa **valor fixo**; alteração de valor (reajuste) segue RN-006. Recorrência de valor variável (com teto) fica para v2.
- **RN-026** — Nunca criar recorrência sem aceite explícito do pagador registrado (timestamp + canal). O link de adesão identifica contrato e pagador de forma não-enumerável (token ≥128 bits).

## D. Régua de cobrança (dunning) no WhatsApp

- **RN-030** — Régua default (configurável por tenant, passos on/off e offsets editáveis):
  | Passo | Quando | Conteúdo (template) |
  |---|---|---|
  | Lembrete | D-3 | lembrete amigável + QR/copia-e-cola (ou aviso de débito automático se modo auto) |
  | Cobrança | D0 | cobrança do dia + Pix copia-e-cola |
  | Atraso 1 | D+1 | aviso leve de atraso + Pix |
  | Atraso 2 | D+3 | cobrança direta + Pix (valor atualizado se multa/juros) |
  | Atraso 3 | D+7 | tom firme + aviso de consequência configurada (suspensão do serviço etc.) |
  | Pré-suspensão | D+15 | último aviso antes da política do tenant |
- **RN-031** — Parada imediata: pagamento confirmado (webhook) cancela TODOS os passos pendentes daquela cobrança em ≤60s e dispara recibo. Teste obrigatório: pagar entre o agendamento e o envio de um passo NÃO pode gerar cobrança pós-pagamento.
- **RN-032** — Janela de envio: apenas horário comercial do tenant (default 08:30–20:00, seg–sáb; nunca domingo/feriado nacional). Passo que cairia fora da janela desliza para a próxima abertura. Máx. **1 mensagem de cobrança por pagador por dia** (agregando múltiplas cobranças do mesmo pagador em 1 mensagem).
- **RN-033** — Opt-out do canal: pagador que responder "PARAR" (ou variações configuradas) não recebe mais mensagens de WhatsApp; régua migra para e-mail (se houver) e o tenant é alertado para cobrar por outro meio. Obrigatório manter registro do opt-out (LGPD/boas práticas Meta).
- **RN-034** — Resposta do pagador na conversa de cobrança (ex.: "já paguei", "posso pagar sexta?") gera notificação no painel (fila "respostas") — MVP não interpreta com IA; v1.1 classifica e sugere ação (promessa de pagamento).
- **RN-035** — Promessa de pagamento (registrada manualmente no MVP): silencia a régua até a data prometida +1; não cumprida → retoma no passo em que parou, com passo extra "lembrete de promessa".
- **RN-036** — Todo envio registra: template usado, destino, status (enviado/entregue/lido/falha), custo estimado. Falha de entrega (número inválido/sem WhatsApp) → flag no pagador + tarefa para o tenant corrigir cadastro.

### D.1 Canal assistido (click-to-chat) — plano Grátis

- **RN-037** — **Canal de envio por tenant**: `assisted` (default do plano Grátis) ou `automatic` (Cloud API, planos pagos). No canal `assisted` a régua NÃO envia nada sozinha: cada passo vira uma **tarefa de envio** na lista do dia, com a mensagem pronta (mesmo template, variáveis resolvidas — nome, valor, vencimento, Pix copia-e-cola) e um botão que abre `https://wa.me/<E164>?text=<mensagem URL-encoded>`. O usuário envia do próprio WhatsApp (Web/celular). Parada por pagamento (RN-031) remove tarefas pendentes da cobrança igualmente; agregação por pagador (RN-032) também vale — 1 tarefa por pagador/dia. Janela de envio vira orientação visual ("melhor horário"), não bloqueio.
- **RN-038** — **Registro do envio assistido**: o clique no botão marca a tarefa como enviada (`sent_manual`, com desfazer), registrada em `message_log` com `channel='wa_link'` e `delivery='manual'`. Não há status de entrega/leitura (limitação do canal — explícita na UI). Envio assistido não consome franquia de mensagens Meta (RN-051). Migração para `automatic` preserva histórico e a régua configurada.
- **RN-039** — **Pix sem PSP (plano Grátis)**: cobrança sai com **BR Code estático com valor**, gerado localmente a partir da chave Pix informada pelo tenant (payload EMV/BCB com CRC validado) — sem conta em PSP, sem custo. Consequência: sem webhook → **conciliação é manual** (baixa RN-015 em 1 clique na lista do dia). Ao conectar PSP, o QR dinâmico (e a conciliação automática) assume sem mudança de fluxo para o usuário.

## E. Pagamentos e conciliação

- **RN-040** — Fonte de verdade de liquidação = webhook do PSP (Pix recebido/débito efetivado). Processamento idempotente por `e2eid`/`txid` (chave única). Polling de reconciliação 1x/dia como rede de segurança (buscar cobranças `issued` vencidas ±5 dias e conferir status no PSP).
- **RN-041** — Pagamento a menor: registrar pagamento parcial, manter cobrança `overdue` com saldo restante; régua continua sobre o saldo (mensagem ajustada). Pagamento a maior/duplicado: registrar excedente como crédito do pagador, aplicado automaticamente na próxima cobrança; tenant pode optar por devolver via PSP (ação manual).
- **RN-042** — Devolução/estorno Pix (MED ou devolução pelo cliente): webhook → cobrança volta a `overdue`, evento registrado, tenant alertado (fila "atenção").
- **RN-043** — Recibo automático pós-baixa via template WhatsApp com: valor, competência, forma (Pix Automático/Pix/dinheiro...), CNPJ/nome do tenant. (Recibo ≠ nota fiscal; NFS-e é v2 via API parceira.)
- **RN-044** — Painel "hoje": vencem hoje / atrasados / pagos hoje / respostas pendentes — é a tela default da secretária.

## F. Planos do SaaS, franquias e billing (nosso)

- **RN-050** — Limite do plano = **cobranças emitidas/mês** (não nº de cadastros). 80% da franquia → aviso; 100% → continua emitindo e cobra excedente por cobrança (nunca parar a cobrança do cliente por franquia).
- **RN-051** — Franquia de mensagens WhatsApp: régua padrão consome ~4–6 msgs/cobrança; incluído fair use de 8 msgs/cobrança; excedente repassado ao custo +30%.
- **RN-052** — Trial 14 dias com funcionalidade completa e até 50 cobranças; sem cartão. Conversão assistida (onboarding white-glove nos 50 primeiros tenants).
- **RN-053** — Inadimplência do tenant (dogfooding da própria régua): D+7 aviso, D+15 bloqueio de NOVAS emissões (réguas em andamento continuam), D+30 suspensão total. Dados exportáveis por 90 dias após cancelamento (LGPD/portabilidade).
- **RN-054** — **Plano Grátis (envio assistido)**: 1 usuário; até **30 pagadores ativos** e **50 cobranças emitidas/mês**; canal `assisted` apenas (RN-037); Pix estático local (RN-039); sem Pix Automático, sem envio automático, dashboard básico. Sem cartão para começar; sem prazo de expiração. Atingiu o limite → bloqueia criação de NOVOS pagadores/cobranças (nunca afeta cobranças existentes) + CTA de upgrade contextual (RN-050 continua valendo só para planos pagos). Downgrade de pago para Grátis: permitido se dentro dos limites; canal volta a `assisted`.

## G. Multi-tenancy e permissões

- **RN-060** — Papéis: `owner` (tudo), `manager` (tudo menos billing do SaaS e exclusão do tenant), `staff` (operação do dia: ver/cobrar/baixar/responder; não altera régua nem planos).
- **RN-061** — Toda query filtrada por `tenant_id`; testes de isolamento na CI (tentativa de acesso cruzado deve falhar).

## H. Parâmetros regulatórios versionados

- **RN-090** — Tabela `regulatory_params` (chave, valor, vigência): janela de instrução (D-2 úteis), nº máx. retentativas, prazo de retentativa, limites de multa/juros. Toda regra que cita prazo/percentual lê daqui. Mudou a circular do BCB → muda parâmetro, não código.
