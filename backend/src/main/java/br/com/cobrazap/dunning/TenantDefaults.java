package br.com.cobrazap.dunning;

import br.com.cobrazap.messaging.MessageTemplate;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Map;
import java.util.UUID;

/** Régua default (RN-030) + textos pt-BR testados (doc 07 §2.3), criados no registro do tenant. */
@ApplicationScoped
public class TenantDefaults {

    /** offset (dias do vencimento) → chave de template. */
    private static final Map<Integer, String> DEFAULT_STEPS = Map.of(
            -3, "reminder_d3",
            0, "due_today",
            1, "overdue_1",
            3, "overdue_2",
            7, "overdue_3",
            15, "pre_suspension");

    // Textos neutros por vertical: {{cobranca}} resolve para o termo do tenant (mensalidade/
    // contribuição/taxa…) — doc 01/07. A consequência do atraso é a política do tenant (RN-030),
    // não "suspensão de serviço" (que só fazia sentido em academia).
    private static final Map<String, String> DEFAULT_BODIES = Map.of(
            "reminder_d3", """
                    Olá, {{nome}}! 😊 Passando para lembrar: sua {{cobranca}} de {{competencia}} \
                    ({{valor}}) vence dia {{vencimento}}. Para pagar agora, é só copiar o Pix abaixo:

                    {{pix}}

                    Qualquer dúvida, é só responder por aqui. — {{negocio}}""",
            "due_today", """
                    Olá, {{nome}}! Sua {{cobranca}} de {{competencia}} ({{valor}}) vence HOJE. \
                    Pague em segundos com o Pix copia e cola:

                    {{pix}}

                    Obrigado! — {{negocio}}""",
            "overdue_1", """
                    Oi, {{nome}}, tudo bem? Sua {{cobranca}} de {{competencia}} venceu ontem. \
                    Se já pagou, desconsidere esta mensagem 🙏 Senão, aqui está o Pix atualizado ({{valor}}):

                    {{pix}}

                    — {{negocio}}""",
            "overdue_2", """
                    {{nome}}, sua {{cobranca}} de {{competencia}} está em aberto ({{valor}}, \
                    com os acréscimos previstos). Pague com o Pix abaixo e fica tudo certo:

                    {{pix}}

                    Precisa negociar? Responda esta mensagem. — {{negocio}}""",
            "overdue_3", """
                    {{nome}}, ainda não identificamos o pagamento da {{cobranca}} de {{competencia}} \
                    ({{valor}}). Para regularizar, é só usar o Pix abaixo:

                    {{pix}}

                    Se precisar conversar, estamos aqui. — {{negocio}}""",
            "pre_suspension", """
                    {{nome}}, este é um último lembrete: a {{cobranca}} de {{competencia}} \
                    ({{valor}}) está aberta há 15 dias. Regularize hoje para evitar transtornos:

                    {{pix}}

                    — {{negocio}}""",
            "receipt", """
                    Recebemos seu pagamento de {{valor}} ({{competencia}}). Obrigado, {{nome}}! ✅ — {{negocio}}""");

    public void seed(UUID tenantId) {
        DunningPolicy policy = new DunningPolicy();
        policy.id = UUID.randomUUID();
        policy.tenantId = tenantId;
        policy.persist();

        DEFAULT_STEPS.forEach((offset, key) -> {
            DunningStep step = new DunningStep();
            step.id = UUID.randomUUID();
            step.policyId = policy.id;
            step.offsetDays = offset;
            step.templateKey = key;
            step.persist();
        });

        DEFAULT_BODIES.forEach((key, body) -> {
            MessageTemplate template = new MessageTemplate();
            template.id = UUID.randomUUID();
            template.tenantId = tenantId;
            template.key = key;
            template.body = body;
            template.persist();
        });
    }
}
