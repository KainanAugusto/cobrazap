# 09 — Plano de Desenvolvimento · CobraZap

> Premissas: 1 dev (fundador) com desenvolvimento **100% AI-driven** (Claude Code), ~20h/semana. **Lançamento na semana 6** do trial de 14 dias + piso Grátis permanente (produto útil no ar, sem integrações obrigatórias); GA pago na semana 12 com beta na semana 9. Se dedicação for full-time, comprimir para ~7 semanas mantendo a ordem.

## 1. Pré-sprint (semana 0) — GATE de validação

- [ ] 10 entrevistas com donos de academia/escolinha (roteiro no doc 11 §6) — dor confirmada?
- [ ] 3 pré-vendas (R$ 49 de reserva com 50% off no 1º ano, reembolsável) — disposição a pagar confirmada?
- [ ] Conta **Asaas** criada + API key sandbox + leitura da doc Pix/Pix Automático (self-service, ~minutos; não depende de certificado)
- [ ] (Opcional/avançado) conta Efí + sandbox mTLS — só quando for implementar o 2º adapter
- [ ] Meta Business verificado (processo demora — iniciar já; **não bloqueia o lançamento** nem a operação, que roda no assistido)
- **Se <3 pré-vendas: pare e reavalie o ICP antes de codar** — mas o trial+piso reduz o custo do erro: a retenção do trial (gate da S8) é a segunda chance de validação com comportamento real.

## 2. Cronograma (6 sprints de 2 semanas)

### Sprint 1 (S1–2) — Fundação
Repo mono (backend + frontend), CI/CD completo até staging, Docker Compose (PG, Redis, app), Flyway com schema do doc 05, auth JWT + refresh + papéis, CRUD tenant/usuários, telemetria básica (Prometheus/Grafana/Loki), template de testes (unit + Testcontainers).
**Saída:** deploy automático em staging com login funcionando.

### Sprint 2 (S3–4) — Catálogo e importação
CRUD pagadores/planos/contratos com regras RN-001..006, importação CSV/XLSX completa (parse→validação→simulação→confirmação→rollback), telas React correspondentes, seeds de demonstração.
**Saída:** migrar planilha real de teste em <10 min.

### Sprint 3 (S5–6) — Motor de cobrança + envio assistido → **LANÇAMENTO (trial + piso)**
Job de geração (RN-010/011) com idempotência + `job_run` + alertas, estados/eventos (RN-014), multa/juros/pontualidade (RN-012/013) com property tests, baixa manual (RN-015), **BR Code estático local (RN-039) com property tests**, **lista do dia + tarefas wa.me (RN-037/038, E0)**, painel "hoje" simplificado, trial 14d + piso Grátis + badge de dias (RN-052/054), landing + cadastro self-service.
**Saída (fim da S6): em produção** — cadastro→importação→lista do dia→envio em 2 cliques→baixa manual; trial ativo com transição para o piso.

### Sprint 4 (S7–8) — Pix PSP (QR dinâmico) + conciliação
`PixProvider` SPI + **`AsaasPixProvider`** (REST/API key, `payment`+`pixQrCode`, webhook Pix — 1º adapter HTTP real, self-service), conciliação por webhook + reconciliação diária (RN-040), reemissão com valor atualizado, recibo (fila p/ canal ativo), **wizard de conexão self-service (colar API key)**.
**Gate da S8 (dados do trial):** ≥10 tenants em trial ativos e retenção S2 ≥40%? Se não, pausar e investigar antes do investimento em Cloud API.
**Saída:** cobrança gerada→QR emitido→pago no sandbox Asaas→baixa+evento em ≤60s.

### Sprint 5 (S9–10) — Régua WhatsApp automática + BETA
Cloud API: conexão do número (fluxo manual assistido), templates do MVP submetidos, outbox+sender (janela RN-032, agregação, rate limit), parada por pagamento com teste de corrida (RN-031), opt-out (RN-033), fila de respostas (RN-034/035), timeline da cobrança, migração de canal `assisted`→`automatic` (RN-038), billing do SaaS mínimo (trial + medição).
**Beta na semana 9:** 5 design partners (pré-vendas + melhores tenants do Free) operando com acompanhamento diário.

### Sprint 6 (S11–12) — Pix Automático + hardening e GA
Recorrência/cobrança recorrente no sandbox **Asaas** (convite→adesão→instrução→liquidação/retentativa→revogação), tela de adesões (funil), dashboard mensal básico, checklist doc 08 §7 completo, correções do beta, homologação do PSP em produção (roteiro §5), relatório mensal por e-mail, exportações CSV, página de preços completa, documentação de ajuda (10 artigos + 3 vídeos).
**GA no fim da semana 12.** (Plano B: se homologação do Pix Automático apertar, GA sai com QR dinâmico + régua — Pix Automático como beta label, ver §6.)

## 3. Definition of Done (todo item)

1. Código + testes (regra de negócio = teste unitário; fluxo = teste de integração com Testcontainers)
2. RN correspondente citada no PR (rastreabilidade doc 02 → código)
3. Migration versionada e reversível
4. Telemetria: métrica ou log estruturado para o caminho novo
5. Deploy em staging + smoke test
6. Texto de UI revisado (pt-BR, tom do produto)

## 4. Estratégia de testes

| Camada | Ferramenta | Cobertura mínima |
|---|---|---|
| Regras de dinheiro (juros/multa/pró-rata) | JUnit + property-based (jqwik) | todos os RN-01x, arredondamentos, viradas de mês/ano |
| BR Code estático (RN-039) | JUnit + property-based | payload EMV válido p/ vetores conhecidos, CRC16, encoding de nome/cidade, valores-limite |
| Motor + jobs | Testcontainers (PG+Redis), clock fake | idempotência (rodar 2x), corrida RN-031, janelas RN-032 |
| Adapters (Asaas/Efí/Meta) | WireMock com fixtures gravadas do sandbox | contratos + erros (5xx, timeout, fora de ordem, duplicado) |
| API | REST Assured | authz por papel, isolamento de tenant, 7807 |
| E2E crítico | Playwright | onboarding→importar→cobrar→pagar(sandbox)→recibo |
| Carga (leve) | k6 | 10k cobranças/dia simuladas, sender com rate limit |

**Suite "dinheiro" roda em todo commit; E2E noturno.** Bug de dupla cobrança/baixa é P0: teste de regressão obrigatório antes do fix entrar.

## 5. Roteiro de homologação do PSP (produção — Asaas padrão; Efí quando aplicável)

1. Recorrência: criar → aderir (conta real própria) → instrução → débito efetivado → conferir extrato.
2. Retentativa: débito com saldo insuficiente → retentativas → falha final → fallback régua.
3. Revogação no app do banco → RN-024 em produção.
4. QR dinâmico: emissão, pagamento, expiração, reemissão com juros.
5. Webhooks: duplicado (replay), fora de ordem, assinatura inválida (rejeição), queda do endpoint (recuperação via reconciliação).
6. Devolução parcial e total.
**Executar com a própria conta do fundador antes de qualquer cliente.**

## 6. Riscos técnicos e planos B

| Risco | Sinal | Plano B |
|---|---|---|
| Aprovação Meta (Tech Provider/templates) atrasar | semana 8 sem aprovação | onboarding manual via Business Manager do tenant (funciona hoje); Embedded Signup vira v1.1; **tenants seguem operando no canal assistido enquanto isso** |
| Pix Automático do PSP instável/incompleto | falhas recorrentes no sandbox | lançar GA só com QR dinâmico + régua (já entrega a proposta de valor); Pix Automático como beta label |
| Volumetria de webhooks Meta | atraso de status | processar apenas `failed` + inbound em tempo real; `delivered/read` em lote |
| Prazo apertar | fim da S10 sem régua automática estável | cortar dashboard mensal e relatório e-mail do GA (ninguém cancela por falta de gráfico; cancelam por cobrança errada) |
| Trial não tracionar | gate da S8 reprovado (<10 tenants em trial ativos ou retenção S2 <40%) | investigar com os usuários antes de seguir; o motor construído serve o pago de qualquer forma — pivô de canal, não de produto |
| Conversão trial→pago baixa | fim do trial com <12% assinando | ajustar prazo do trial e limites do piso (parâmetros); reforçar CTAs por tempo (US-0.4); onboarding pago já é self-service (Asaas), então a fricção não é técnica |

## 7. Pós-GA (backlog v1.1 priorizado)

1. Fallback e-mail na régua (RN-033) · 2. IA na fila de respostas (classificação + promessa automática) · 3. **`EfiPixProvider` como 2º PSP (avançado, mTLS/Pix Automático nativo)** · 4. Multiunidade · 5. Webhooks outbound · 6. 2FA obrigatório owner · 7. Embedded Signup Meta (self-service do automático) · 8. Periodicidades extras (trimestral/anual).
