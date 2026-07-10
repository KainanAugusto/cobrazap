package br.com.cobrazap.reconciliation;

import br.com.cobrazap.pix.WebhookEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Webhook Efí — Pix recebido (doc 06 §7). Segurança: mTLS terminado na borda (exigência Efí)
 * + validação de txid conhecido no processamento. Regra: gravar bruto SEMPRE, responder 200
 * rápido, nunca 500 por erro de negócio (erro fica no evento p/ reprocesso; a reconciliação
 * diária é a rede de segurança — RN-040).
 */
@Path("/webhooks/efi")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class EfiWebhookResource {

    private static final Logger LOG = Logger.getLogger(EfiWebhookResource.class);

    @Inject
    ObjectMapper json;

    @Inject
    PaymentIngestService ingest;

    @POST
    @Path("/pix")
    public Response pixReceived(String rawBody) {
        try {
            JsonNode root = json.readTree(rawBody);
            JsonNode pixList = root.path("pix");
            if (!pixList.isArray() || pixList.isEmpty()) {
                record(rawBody, null, "payload sem lista pix");
                return Response.ok(Map.of("received", true)).build();
            }
            for (JsonNode item : pixList) {
                String e2eid = item.path("endToEndId").asText(null);
                WebhookEvent event = record(rawBody, e2eid, null);
                if (event == null) {
                    continue; // duplicado (dedupe por e2eid) — RN-040
                }
                try {
                    boolean applied = ingest.apply(new PaymentIngestService.PixReceived(
                            e2eid,
                            item.path("txid").asText(null),
                            new BigDecimal(item.path("valor").asText("0")),
                            parseInstant(item.path("horario").asText(null))));
                    markProcessed(event, applied ? null : "ignorado (txid desconhecido/duplicado)");
                } catch (Exception e) {
                    LOG.error("falha ao processar pix do webhook", e);
                    markProcessed(event, e.getMessage());
                }
            }
        } catch (Exception e) {
            LOG.error("webhook efi ilegível", e);
            record(rawBody, null, "payload ilegível: " + e.getMessage());
        }
        return Response.ok(Map.of("received", true)).build();
    }

    @Transactional
    WebhookEvent record(String payload, String externalId, String error) {
        WebhookEvent event = WebhookEvent.recordOnce("efi", externalId, payload, true);
        if (event != null && error != null) {
            event.error = error;
        }
        return event;
    }

    @Transactional
    void markProcessed(WebhookEvent event, String error) {
        WebhookEvent managed = WebhookEvent.findById(event.id);
        managed.processed = error == null;
        managed.processedAt = Instant.now();
        managed.error = error;
    }

    private static Instant parseInstant(String iso) {
        try {
            return iso == null ? null : OffsetDateTime.parse(iso).toInstant();
        } catch (Exception e) {
            return null;
        }
    }
}
