package br.com.cobrazap.messaging;

import br.com.cobrazap.catalog.Payer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Webhook da Meta Cloud API (doc 06 §7, doc 07 §2.5). GET verifica o `hub.verify_token`;
 * POST valida `X-Hub-Signature-256` (HMAC do app secret) e processa `statuses` (entrega →
 * `message_log.delivery`, falha de número → `payer.wa_invalid`, RN-036) e `messages` (inbound →
 * `payer_reply` + detecção de opt-out "PARAR", RN-033/034). Nunca 500 por erro de negócio.
 */
@Path("/webhooks/meta")
public class MetaWebhookResource {

    private static final Logger LOG = Logger.getLogger(MetaWebhookResource.class);
    private static final Set<String> OPT_OUT = Set.of("PARAR", "PARE", "SAIR", "CANCELAR", "STOP");

    @Inject
    ObjectMapper json;

    @ConfigProperty(name = "cobrazap.whatsapp.verify-token")
    String verifyToken;

    @ConfigProperty(name = "cobrazap.whatsapp.app-secret")
    Optional<String> appSecret;

    /** Handshake de verificação do webhook (doc 07 §2.5). */
    @GET
    @Produces(MediaType.TEXT_PLAIN)
    public Response verify(@QueryParam("hub.mode") String mode,
                           @QueryParam("hub.verify_token") String token,
                           @QueryParam("hub.challenge") String challenge) {
        if ("subscribe".equals(mode) && verifyToken.equals(token)) {
            return Response.ok(challenge).build();
        }
        return Response.status(Response.Status.FORBIDDEN).build();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Transactional
    public Response receive(@HeaderParam("X-Hub-Signature-256") String signature, String rawBody) {
        if (!signatureValid(signature, rawBody)) {
            LOG.warn("webhook meta rejeitado: assinatura inválida");
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }
        try {
            JsonNode root = json.readTree(rawBody);
            for (JsonNode entry : root.path("entry")) {
                for (JsonNode change : entry.path("changes")) {
                    JsonNode value = change.path("value");
                    String phoneNumberId = value.path("metadata").path("phone_number_id").asText(null);
                    WhatsappConnection conn = phoneNumberId == null ? null
                            : WhatsappConnection.find("phoneNumberId", phoneNumberId).firstResult();
                    if (conn == null) {
                        continue; // número não reconhecido
                    }
                    for (JsonNode status : value.path("statuses")) {
                        applyStatus(conn.tenantId, status);
                    }
                    for (JsonNode message : value.path("messages")) {
                        applyInbound(conn.tenantId, message);
                    }
                }
            }
        } catch (Exception e) {
            LOG.error("webhook meta ilegível", e); // nunca 500 (Meta re-tentaria em massa)
        }
        return Response.ok("{\"received\":true}").build();
    }

    /** RN-036: status de entrega → message_log; falha de número inválido marca o pagador. */
    void applyStatus(UUID tenantId, JsonNode status) {
        String waId = status.path("id").asText(null);
        String state = status.path("status").asText(null); // sent/delivered/read/failed
        if (waId == null || state == null) {
            return;
        }
        MessageLog log = MessageLog.byWaMessageId(tenantId, waId);
        if (log != null) {
            log.delivery = state;
        }
        if ("failed".equals(state)) {
            String code = status.path("errors").path(0).path("code").asText("");
            // 131026/131052 ≈ destinatário não é usuário WhatsApp / número inválido (RN-036)
            if (log != null && log.payerId != null
                    && (code.equals("131026") || code.equals("131052"))) {
                Payer payer = Payer.findById(log.payerId);
                if (payer != null) {
                    payer.waInvalid = true;
                }
            }
        }
    }

    /** RN-033/034: inbound → fila de respostas; "PARAR" tira o pagador do canal. */
    void applyInbound(UUID tenantId, JsonNode message) {
        String waId = message.path("id").asText(null);
        String from = message.path("from").asText(null); // E.164 sem '+'
        String body = message.path("text").path("body").asText("");
        if (waId == null || from == null) {
            return;
        }
        if (MessageLog.byWaMessageId(tenantId, waId) != null) {
            return; // já processado (idempotência por wa_message_id)
        }
        Payer payer = Payer.findByPhone(tenantId, "+" + from);
        if (payer == null) {
            return; // remetente não é pagador cadastrado
        }

        MessageLog log = new MessageLog();
        log.id = UUID.randomUUID();
        log.tenantId = tenantId;
        log.payerId = payer.id;
        log.direction = "inbound";
        log.channel = "whatsapp";
        log.waMessageId = waId;
        log.bodyPreview = body.length() > 200 ? body.substring(0, 200) : body;
        log.delivery = null;
        log.persist();

        if (OPT_OUT.contains(body.trim().toUpperCase())) {
            payer.waOptOut = true;                 // RN-033
            payer.waOptOutAt = Instant.now();
            return;
        }

        PayerReply reply = new PayerReply();
        reply.id = UUID.randomUUID();
        reply.tenantId = tenantId;
        reply.payerId = payer.id;
        reply.messageLogId = log.id;
        reply.body = body;
        reply.persist();
    }

    private boolean signatureValid(String signatureHeader, String rawBody) {
        String secret = appSecret.filter(s -> !s.isBlank()).orElse(null);
        if (secret == null) {
            return true; // dev: validação desligada
        }
        if (signatureHeader == null || !signatureHeader.startsWith("sha256=")) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return java.security.MessageDigest.isEqual(
                    ("sha256=" + hex).getBytes(StandardCharsets.UTF_8),
                    signatureHeader.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            LOG.error("falha ao validar assinatura meta", e);
            return false;
        }
    }
}
