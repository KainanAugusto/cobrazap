# 11 — Go-to-Market · CobraZap

## 1. Posicionamento e mensagem

- **Categoria:** automação de cobrança recorrente via WhatsApp (Pix Automático + régua).
- **Mercado (horizontal):** qualquer negócio que recebe pagamento recorrente e cobra na mão. **Go-to-market por cunha vertical** (§3): a mensagem é adaptada por segmento, mas o produto é o mesmo.
- **Promessa central:** "Pare de correr atrás de quem deve." — o produto **vende tempo e tranquilidade** (parar de lembrar, parar de constranger), além da receita recuperada.
- **O inimigo (concorrente real):** não são ERPs verticais (Tecnofit/Pacto/etc.) — a maior parte deste mercado **nem tem ERP**. O concorrente é o **status quo: Excel + WhatsApp na mão + Pix copia-e-cola**. A briga é contra a *inércia/não-consumo*, não contra um software nomeado. (ERP só é objeção nos poucos verticais que já têm cobrança embutida — nota de rodapé por-cunha, não a tese.)
- **Mensagens por persona:**
  - Dono: "Recupere horas da sua semana e derrube a inadimplência sem virar cobrador — preço fixo, sem % do que você recebe."
  - Secretária: "A lista do dia pronta e as mensagens saem sozinhas — inclusive o recibo."
  - Pagador: "Pagar sem pensar: autorizou uma vez, caiu todo mês. Atrasos tratados com educação."
- **Prova:** widget "recuperado pela régua" (US-7.3) + horas economizadas + cases da cunha com números reais.

> **Risco nº 1 (de founder), acima de tudo: o cliente paga por isso?** Meta aprovada, Asaas funcionando, arquitetura e LGPD perfeitas não valem nada se ninguém pagar. PMF > tudo. A dependência da Meta é risco do *valor do tier automático* (o assistido funciona sem ela), não da existência do negócio. Por isso o primeiro objetivo do GTM não é escala — é **provar WTP numa cunha estreita** (ver §2/§3).

## 2. Sequência de lançamento

| Fase | Quando | O quê |
|---|---|---|
| Validação | semana 0 | 10 entrevistas + 3 pré-vendas (GATE do doc 09) |
| **Lançamento Trial + piso** | semana 6 | cadastro self-service no ar: trial de 14 dias (tudo liberado) + piso Grátis permanente (envio assistido, doc 03 E0) — divulgação em comunidades do nicho + rede local; meta 10 tenants em trial ativos até a S8 (gate do doc 09) |
| Beta fechado (pago) | semanas 9–12 | 5 design partners (pré-vendas + melhores usuários do trial; grátis 3 meses em troca de case + depoimento por escrito) |
| Lançamento local | M3–M4 | saturar a SUA cidade/região: visitas presenciais a academias (você conhece o balcão), meta 15 clientes locais — densidade gera boca-a-boca |
| Escala por canais | M4+ | parcerias + conteúdo + ads (abaixo) |

## 3. Canais (priorizados)

> **Produto horizontal, execução por cunha.** Os canais abaixo são o **playbook da primeira cunha** (serviços de mensalidade — fitness/educação/saúde/estética), não a definição do mercado. Cada cunha nova (ex.: cursos livres, clínicas, depois condomínios/associações com termo próprio) **replica o mesmo playbook** trocando comunidades, parceiros e copy. Abrir para "todos os segmentos" ao mesmo tempo dilui a mensagem e estoura o CAC — dominar uma cunha gera os cases-referência que destravam as próximas (bowling pin).
>
> **Experimento de WTP antes de escalar (o teste que o código não responde):** 1 cunha, **10–20 clientes pagando de verdade desde o dia 1** (mesmo com desconto de *early adopter*), medindo **ativação** (importou base + rodou o 1º ciclo), **retenção em 2–3 ciclos** e **conversão trial→pago real**. Só depois de WTP provado é que faz sentido investir em aquisição paga. *(Pré-requisito de engenharia acoplado: o checkout de assinatura ainda não existe — construí-lo é o mesmo passo que rodar este experimento; ver doc 12.)*

0. **Trial + piso Grátis (PLG — o canal nº 0)**: o cadastro gratuito É a isca de todos os outros canais — todo conteúdo, post e abordagem termina em "comece grátis em 10 minutos, sem cartão e sem conectar nada". A oferta é dupla: **"14 dias com tudo liberado"** (experimenta o produto pago inteiro, sem cartão) **e um piso Grátis permanente** para nunca parar de operar. Conversão dentro do produto por gatilho de uso + relógio do trial (doc 10 §2). Mensagem: "Pare de redigir cobrança uma a uma HOJE: importe sua planilha e envie tudo em 2 cliques, de graça — 14 dias com tudo liberado."
1. **Parcerias com contadores e consultorias fitness** (o canal-mestre): contador de academia influencia a decisão financeira. Programa: 20% recorrente vitalício por indicação ativa + material pronto. Meta: 30 parceiros ativos no ano 1. Abordagem: lista de escritórios contábeis das cidades-alvo, oferta de webinar "como reduzir inadimplência dos seus clientes de fitness".
2. **Comunidades de donos de academia/escolinha**: grupos de Facebook/WhatsApp/Instagram do setor (ex.: comunidades de gestão fitness). Estratégia: conteúdo útil (planilha de inadimplência grátis, benchmark), nunca spam; 2 posts/semana de valor + resposta a dúvidas.
3. **Conteúdo SEO/YouTube (aposta de médio prazo)**: a categoria "pix automático para academia/escolinha/curso" está nascendo — fácil rankear agora. 2 artigos/semana + 1 vídeo/semana (roteiro: dor→número→demo 3 min). Palavras: "como cobrar mensalidade atrasada", "pix automático academia", "reduzir inadimplência escolinha" + cauda do Grátis: "mensagem de cobrança pronta para WhatsApp", "app grátis para cobrar mensalidade", "modelo de mensagem de cobrança educada" (cada artigo com CTA para o plano Grátis).
4. **Ads Meta (Instagram) locais**: campanhas segmentadas por cidade + interesse (donos de negócio fitness), criativo = vídeo de 40s da régua funcionando. Orçamento inicial R$ 1.500/mês no M4, escalar se CAC ≤ R$ 350.
5. **Cold outreach WhatsApp/presencial**: lista de academias no Google Maps por cidade; mensagem curta com a calculadora de ROI personalizada ("300 alunos × R$ 120 × 20% de atraso = R$ 7.200/mês parados. Recupero 40% disso pra você por R$ 197."). 20 abordagens/dia geram ~2 demos.

## 4. Playbook de vendas

- **Demo de 20 min (roteiro fixo):** 3 min dor (números DELE — perguntar base e ticket antes) → 10 min fluxo real (importa planilha exemplo, dispara régua no celular DELE, mostra painel "hoje") → 5 min calculadora de ROI → fechamento com oferta de onboarding assistido grátis.
- **Calculadora de ROI** (página pública + planilha): base × ticket × % atraso atual × 40% de recuperação vs preço do plano. É a peça central de TODA venda.
- **Objeções mapeadas:**
  - "Já uso Asaas/banco" → "Perfeito — o CobraZap conecta na sua conta Asaas com 1 chave de API; a régua e o débito automático entram em cima, preço fixo, sem taxa nossa por cobrança." (Quem já tem Asaas ativa em 2 min; quem não tem, cria — ou usa Efí.)
  - "Meu aluno não vai autorizar débito" → "Não precisa: quem não autorizar recebe o Pix na régua. A adesão é bônus — e cresce sozinha porque é cômodo."
  - "WhatsApp cobrando vai irritar" → mostrar os textos (educados, com tom escolhido por ele) + opt-out automático + estatística do beta.
  - "Tá caro" → ROI: "quantas mensalidades suas isso representa? E quantas você recupera?"
- **Onboarding white-glove (primeiros 50):** call de 40 min, importamos a planilha juntos, 1ª régua no ar no mesmo dia. Ativação (1ª cobrança liquidada ≤7 dias) é o KPI do onboarding.

## 5. Funil e metas (M4+)

| Etapa | Taxa-alvo | Volume p/ 15 clientes/mês |
|---|---|---|
| Leads (todas as fontes) | — | ~300 |
| Lead → cadastro (início do trial 14d) | 20% | 60 |
| Trial → ativado (1ª mensagem/cobrança ≤48h) | 60% | 36 |
| Ativado → assina (até 14d após o trial) | ~45% | ~16 |

Quem não assina não some: cai no piso Grátis e segue no funil de nurture (CTAs por uso + relógio). Métricas semanais no painel do fundador: leads por canal, cadastros/trials, ativação, **conversão trial→pago**, CAC por canal, churn + motivo (entrevista de saída obrigatória).

## 6. Roteiro de entrevista de validação (semana 0)

1. Como você cobra hoje? (meio, quem faz, quanto tempo/semana)
2. Quantos % atrasam? Quanto disso vira perda? (número em R$)
3. O que já tentou? Por que parou?
4. Se a mensalidade caísse sozinha via Pix e o atrasado fosse cobrado automaticamente no WhatsApp, o que mudaria?
5. Quanto pagaria por isso? (âncora depois: R$ 197)
6. **Fechamento:** "Estou construindo exatamente isso. R$ 49 hoje reservam 50% off no 1º ano — topa?" (pré-venda = validação real)

## 7. Marca e ativos de lançamento

- Domínios: `cobrazap.com.br` + `pay.cobrazap.com.br` (páginas de pagamento/adesão). Registrar marca no INPI (classe 42) no M1 — barato e evita dor futura.
- Site: 1 landing (promessa + vídeo 90s + calculadora ROI + preços + cadastro trial).
- Materiais: PDF de 1 página para parceiros contadores; 3 vídeos de demo; 10 artigos de ajuda.
- Prova social desde o beta: depoimento em vídeo de 2 design partners é pré-requisito do GA (combinar na entrada do beta).
