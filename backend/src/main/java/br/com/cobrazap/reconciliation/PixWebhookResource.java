package br.com.cobrazap.reconciliation;

import br.com.cobrazap.pix.WebhookEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Webhook Pix genérico por PSP (doc 06 §7): {@code POST /webhooks/{psp}/pix}, {psp} ∈ {asaas, efi}.
 * Contrato invariante: grava o bruto SEMPRE em {@code webhook_event}, responde 200 rápido, nunca
 * 500 por erro de negócio (o erro fica no evento p/ reprocesso; a reconciliação diária é a rede
 * de segurança — RN-040). Dedupe por {@code (provider, external_id)}. O parsing é resolvido por
 * provider: Asaas envia um evento único {@code {event, payment:{id,value,...}}}; Efí envia um array
 * {@code pix[]} com {@code endToEndId/txid/valor/horario}.
 */
@Path("/webhooks/{psp}")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PixWebhookResource {

    private static final Logger LOG = Logger.getLogger(PixWebhookResource.class);
    private static final Set<String> SUPPORTED = Set.of("asaas", "efi");

    @Inject
    ObjectMapper json;

    @Inject
    PaymentIngestService ingest;

    /** Segredo compartilhado do webhook Asaas (doc 06 §7); ausente/vazio = validação desligada (dev). */
    @ConfigProperty(name = "cobrazap.pix.asaas.webhook-token")
    java.util.Optional<String> asaasWebhookToken;

    @POST
    @Path("/pix")
    public Response pixReceived(@PathParam("psp") String psp,
                               @HeaderParam("asaas-access-token") String asaasToken,
                               String rawBody) {
        if (!SUPPORTED.contains(psp)) {
            record(psp, rawBody, null, "provider não suportado: " + psp);
            return Response.ok(Map.of("received", true)).build();
        }
        // Autenticidade do webhook: com token configurado, exige o header do PSP (rejeita forjados).
        String expectedToken = asaasWebhookToken.filter(t -> !t.isBlank()).orElse(null);
        if ("asaas".equals(psp) && expectedToken != null && !expectedToken.equals(asaasToken)) {
            LOG.warn("webhook asaas rejeitado: token ausente/incorreto");
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }
        try {
            JsonNode root = json.readTree(rawBody);
            List<PaymentIngestService.PixReceived> events = "asaas".equals(psp)
                    ? parseAsaas(root) : parseEfi(root);
            if (events.isEmpty()) {
                record(psp, rawBody, null, "payload sem pagamento reconhecível");
                return Response.ok(Map.of("received", true)).build();
            }
            for (PaymentIngestService.PixReceived pix : events) {
                String externalId = pix.e2eid() != null ? pix.e2eid() : pix.txid();
                WebhookEvent event = record(psp, rawBody, externalId, null);
                if (event == null) {
                    continue; // duplicado (dedupe por provider+external_id) — RN-040
                }
                try {
                    boolean applied = ingest.apply(pix);
                    markProcessed(event, applied ? null : "ignorado (txid desconhecido/duplicado)");
                } catch (Exception e) {
                    LOG.error("falha ao processar pix do webhook " + psp, e);
                    markProcessed(event, e.getMessage());
                }
            }
        } catch (Exception e) {
            LOG.error("webhook " + psp + " ilegível", e);
            record(psp, rawBody, null, "payload ilegível: " + e.getMessage());
        }
        return Response.ok(Map.of("received", true)).build();
    }

    // Eventos/estados Asaas que significam "pago" (espelham AsaasPixProvider.fetchDocStatus)
    private static final Set<String> ASAAS_SETTLED_EVENTS = Set.of("PAYMENT_RECEIVED", "PAYMENT_CONFIRMED");
    private static final Set<String> ASAAS_SETTLED_STATUS = Set.of("RECEIVED", "CONFIRMED", "RECEIVED_IN_CASH");

    /**
     * Eventos de Pix Automático — recorrência e cobrança recorrente (doc 06 §7, RN-023/024).
     * Grava o bruto SEMPRE (auditoria/reprocesso); o parse por PSP entra com o adapter real:
     * TODO(sandbox-asaas): mapear eventos de ativação (→ pix_authorization.status='active'),
     *  revogação (→ 'revoked' + contratos para modo manual + notificações, RN-024) e resultado
     *  de débito (ok → PaymentIngest; falha final → charge 'overdue' + fallback régua, RN-023).
     */
    @POST
    @Path("/pixauto")
    public Response pixAutoEvent(@PathParam("psp") String psp,
                                 @HeaderParam("asaas-access-token") String asaasToken,
                                 String rawBody) {
        if (!SUPPORTED.contains(psp)) {
            record(psp, rawBody, null, "provider não suportado: " + psp);
            return Response.ok(Map.of("received", true)).build();
        }
        String expected = asaasWebhookToken.filter(t -> !t.isBlank()).orElse(null);
        if ("asaas".equals(psp) && expected != null && !expected.equals(asaasToken)) {
            LOG.warn("webhook pixauto asaas rejeitado: token ausente/incorreto");
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }
        record(psp, rawBody, null, "pixauto: aguardando adapter real (evento bruto registrado)");
        return Response.ok(Map.of("received", true)).build();
    }

    /** Asaas: evento único {event, payment:{id,value,paymentDate,...}} — txid = payment id. */
    private List<PaymentIngestService.PixReceived> parseAsaas(JsonNode root) {
        JsonNode payment = root.path("payment");
        if (payment.isMissingNode() || payment.path("id").isMissingNode()) {
            return List.of();
        }
        String paymentId = payment.path("id").asText(null);
        if (paymentId == null) {
            return List.of();
        }
        // Só liquida em evento/estado de pagamento recebido. Eventos como OVERDUE/DELETED/REFUNDED
        // NÃO viram baixa (e não consomem a chave de dedupe payment.id — external_id fica null aqui),
        // senão suprimiriam o PAYMENT_RECEIVED legítimo posterior.
        boolean settled = ASAAS_SETTLED_EVENTS.contains(root.path("event").asText(""))
                || ASAAS_SETTLED_STATUS.contains(payment.path("status").asText(""));
        if (!settled) {
            return List.of();
        }
        BigDecimal value = money(payment.path("value").asText("0"));
        Instant paidAt = parseDate(payment.path("paymentDate").asText(
                payment.path("clientPaymentDate").asText(null)));
        // e2eid = payment id: idempotência a nível de pagamento (replay de RECEIVED/CONFIRMED)
        return List.of(PaymentIngestService.PixReceived
                .fromWebhook("asaas", paymentId, paymentId, value, paidAt));
    }

    /** Efí: array pix[] com endToEndId/txid/valor/horario. */
    private List<PaymentIngestService.PixReceived> parseEfi(JsonNode root) {
        JsonNode pixList = root.path("pix");
        if (!pixList.isArray() || pixList.isEmpty()) {
            return List.of();
        }
        var out = new java.util.ArrayList<PaymentIngestService.PixReceived>();
        for (JsonNode item : pixList) {
            out.add(PaymentIngestService.PixReceived.fromWebhook(
                    "efi",
                    item.path("endToEndId").asText(null),
                    item.path("txid").asText(null),
                    money(item.path("valor").asText("0")),
                    parseInstant(item.path("horario").asText(null))));
        }
        return out;
    }

    @Transactional
    WebhookEvent record(String provider, String payload, String externalId, String error) {
        WebhookEvent event = WebhookEvent.recordOnce(provider, externalId, payload, true);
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

    /** Valor recebido normalizado a 2 casas (BRL) — aceita número ou string do PSP. */
    private static BigDecimal money(String raw) {
        return new BigDecimal(raw).setScale(2, RoundingMode.HALF_UP);
    }

    private static Instant parseInstant(String iso) {
        try {
            return iso == null ? null : OffsetDateTime.parse(iso).toInstant();
        } catch (Exception e) {
            return null;
        }
    }

    private static Instant parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        Instant asInstant = parseInstant(value);
        if (asInstant != null) {
            return asInstant;
        }
        try {
            return LocalDate.parse(value).atStartOfDay(java.time.ZoneId.of("America/Sao_Paulo")).toInstant();
        } catch (Exception e) {
            return null;
        }
    }
}
