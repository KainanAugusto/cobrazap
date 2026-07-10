package br.com.cobrazap.messaging;

import br.com.cobrazap.billingengine.Charge;
import br.com.cobrazap.billingengine.ChargePricing;
import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.pix.StaticBrCode;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lista do dia do canal assistido (RN-037/038): tarefas `awaiting_manual` agregadas
 * por pagador (RN-032: 1 mensagem/pagador/dia), com mensagem resolvida, Pix copia-e-cola
 * (BR Code estático — RN-039) e link wa.me. Clique = enviado (`sent_manual`, com desfazer).
 */
@Path("/api/v1/send-tasks")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
public class SendTaskResource {

    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter COMPETENCE = DateTimeFormatter.ofPattern("MM/yyyy");

    @Inject
    TenantContext ctx;

    @Inject
    ChargePricing pricing; // memória de cálculo compartilhada (valor atualizado do dia)

    @Inject
    br.com.cobrazap.pix.QrService qrService;

    @GET
    public List<Map<String, Object>> today() {
        Tenant tenant = Tenant.findById(ctx.tenantId());
        ZoneId zone = ZoneId.of(tenant.timezone);
        LocalDate today = LocalDate.now(zone);
        Instant endOfDay = today.plusDays(1).atStartOfDay(zone).toInstant();

        List<MessageOutbox> pending = MessageOutbox.list(
                "tenantId = ?1 and status = 'awaiting_manual' and scheduledFor < ?2 "
                        + "order by payerId, scheduledFor", ctx.tenantId(), endOfDay);

        // Agrega por pagador (RN-032)
        Map<UUID, List<MessageOutbox>> byPayer = new LinkedHashMap<>();
        for (MessageOutbox task : pending) {
            byPayer.computeIfAbsent(task.payerId, k -> new ArrayList<>()).add(task);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (var entry : byPayer.entrySet()) {
            Payer payer = Payer.findById(entry.getKey());
            if (payer == null || payer.deletedAt != null || payer.waOptOut) {
                continue;
            }
            List<MessageOutbox> tasks = entry.getValue();
            String message = renderMessage(tenant, payer, tasks, today);
            var json = new LinkedHashMap<String, Object>();
            json.put("id", tasks.get(0).id);
            json.put("outbox_ids", tasks.stream().map(t -> t.id).toList());
            json.put("payer", Map.of("id", payer.id, "name", payer.name, "phone_e164", payer.phoneE164));
            json.put("charges", tasks.stream().map(t -> {
                Charge charge = Charge.findById(t.chargeId);
                return Map.of("charge_id", charge.id,
                        "description", charge.description == null ? "" : charge.description,
                        "total_due", pricing.currentTotal(charge, today).toPlainString(),
                        "due_date", charge.dueDate.toString(),
                        "status", charge.status);
            }).toList());
            json.put("template_key", tasks.get(tasks.size() - 1).templateKey);
            json.put("message_text", message);
            json.put("wa_link", waLink(payer.phoneE164, message));
            json.put("status", "awaiting_manual");
            result.add(json);
        }
        return result;
    }

    /** RN-038: clique marca a tarefa agregada do pagador como enviada (com desfazer). */
    @POST
    @Path("/{id}/mark-sent")
    @Transactional
    public Map<String, Object> markSent(@PathParam("id") UUID id) {
        MessageOutbox anchor = requireTask(id);
        List<MessageOutbox> group = groupOf(anchor, "awaiting_manual");
        for (MessageOutbox task : group) {
            task.status = "sent_manual";
            task.sentAt = Instant.now();

            MessageLog log = new MessageLog();
            log.id = UUID.randomUUID();
            log.tenantId = task.tenantId;
            log.payerId = task.payerId;
            log.chargeId = task.chargeId;
            log.templateKey = task.templateKey;
            log.persist();
        }
        return Map.of("status", "sent_manual", "tasks_marked", group.size());
    }

    @POST
    @Path("/{id}/unmark")
    @Transactional
    public Map<String, Object> unmark(@PathParam("id") UUID id) {
        MessageOutbox anchor = requireTask(id);
        List<MessageOutbox> group = groupOf(anchor, "sent_manual");
        for (MessageOutbox task : group) {
            task.status = "awaiting_manual";
            task.sentAt = null;
        }
        return Map.of("status", "awaiting_manual", "tasks_unmarked", group.size());
    }

    private MessageOutbox requireTask(UUID id) {
        MessageOutbox task = MessageOutbox.find("tenantId = ?1 and id = ?2", ctx.tenantId(), id)
                .firstResult();
        if (task == null) {
            throw new ProblemException(404, "task-not-found", "Tarefa não encontrada", "");
        }
        return task;
    }

    /** Grupo do dia do mesmo pagador (a tarefa exibida é agregada — RN-032). */
    private List<MessageOutbox> groupOf(MessageOutbox anchor, String status) {
        Tenant tenant = Tenant.findById(ctx.tenantId());
        ZoneId zone = ZoneId.of(tenant.timezone);
        Instant endOfDay = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant();
        return MessageOutbox.list(
                "tenantId = ?1 and payerId = ?2 and status = ?3 and scheduledFor < ?4",
                ctx.tenantId(), anchor.payerId, status, endOfDay);
    }

    private String renderMessage(Tenant tenant, Payer payer, List<MessageOutbox> tasks, LocalDate today) {
        StringBuilder message = new StringBuilder();
        for (MessageOutbox task : tasks) {
            Charge charge = Charge.findById(task.chargeId);
            BigDecimal total = pricing.currentTotal(charge, today);
            MessageTemplate template = MessageTemplate.of(tenant.id, task.templateKey);
            String body = template != null ? template.body : "{{nome}}, sua mensalidade de {{valor}} "
                    + "vence dia {{vencimento}}. Pix: {{pix}} — {{negocio}}";
            String pix = body.contains("{{pix}}") ? pixOf(tenant, charge, total, payer) : "";
            if (!message.isEmpty()) {
                message.append("\n\n");
            }
            message.append(body
                    .replace("{{nome}}", firstName(payer.name))
                    .replace("{{valor}}", "R$ " + total.toPlainString().replace(".", ","))
                    .replace("{{vencimento}}", charge.dueDate.format(BR_DATE))
                    .replace("{{competencia}}", charge.competence != null
                            ? charge.competence.format(COMPETENCE)
                            : (charge.description == null ? "" : charge.description))
                    .replace("{{pix}}", pix)
                    .replace("{{negocio}}", tenant.name));
        }
        return message.toString();
    }

    /** RN-039: QR dinâmico assume quando há PSP conectado; senão BR Code estático da chave do tenant. */
    private String pixOf(Tenant tenant, Charge charge, BigDecimal amount, Payer payer) {
        String dynamic = qrService.dynamicCopyPaste(tenant, charge, amount, payer.name);
        if (dynamic != null) {
            return dynamic;
        }
        if (tenant.pixStaticKey == null || tenant.pixStaticKey.isBlank()) {
            throw new ProblemException(409, "pix-key-missing", "Chave Pix não configurada",
                    "Configure sua chave Pix em Configurações para gerar o copia e cola (RN-039).");
        }
        return StaticBrCode.generate(tenant.pixStaticKey, amount, tenant.name,
                "BRASIL", "CZP" + payer.id.toString().replace("-", "").substring(0, 20));
    }

    static String waLink(String phoneE164, String message) {
        String phone = phoneE164.replace("+", "");
        String text = URLEncoder.encode(message, StandardCharsets.UTF_8).replace("+", "%20");
        return "https://wa.me/" + phone + "?text=" + text;
    }

    static String firstName(String full) {
        int space = full.indexOf(' ');
        return space > 0 ? full.substring(0, space) : full;
    }
}
