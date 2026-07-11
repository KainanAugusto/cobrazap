package br.com.cobrazap.messaging;

import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fila de respostas dos pagadores (RN-034/035, US-5.4). O atendente marca cada resposta como
 * paga (leva à baixa manual), promessa (data → silencia a régua) ou outro. MVP não interpreta
 * com IA.
 */
@Path("/api/v1/replies")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class RepliesResource {

    @Inject
    TenantContext ctx;

    public record HandleRequest(@NotBlank String resolution, LocalDate promiseDate) {
    }

    @GET
    public List<Map<String, Object>> pending() {
        return PayerReply.<PayerReply>list(
                        "tenantId = ?1 and status = 'pending' order by createdAt", ctx.tenantId())
                .stream().map(this::toJson).toList();
    }

    @POST
    @Path("/{id}/handle")
    @Transactional
    public Map<String, Object> handle(@PathParam("id") UUID id, HandleRequest req) {
        PayerReply reply = PayerReply.find("tenantId = ?1 and id = ?2", ctx.tenantId(), id).firstResult();
        if (reply == null) {
            throw new ProblemException(404, "reply-not-found", "Resposta não encontrada", "");
        }
        switch (req.resolution()) {
            case "paid" -> reply.status = "handled_paid";
            case "promise" -> {
                if (req.promiseDate() == null || req.promiseDate().isBefore(LocalDate.now())) {
                    throw new ProblemException(422, "invalid-promise-date", "Data de promessa inválida",
                            "Informe uma data futura para a promessa de pagamento (RN-035).");
                }
                reply.status = "handled_promise";
                reply.promiseDate = req.promiseDate();
            }
            case "other" -> reply.status = "handled_other";
            default -> throw new ProblemException(422, "invalid-resolution", "Resolução inválida",
                    "Use: paid, promise ou other.");
        }
        reply.handledBy = ctx.userId();
        reply.handledAt = Instant.now();
        return toJson(reply);
    }

    private Map<String, Object> toJson(PayerReply reply) {
        Payer payer = Payer.findById(reply.payerId);
        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("id", reply.id);
        json.put("payer", payer == null ? null
                : Map.of("id", payer.id, "name", payer.name, "phone_e164", payer.phoneE164));
        json.put("charge_id", reply.chargeId);
        json.put("body", reply.body);
        json.put("status", reply.status);
        json.put("promise_date", reply.promiseDate);
        json.put("created_at", reply.createdAt);
        return json;
    }
}
