package br.com.cobrazap.pix;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Adapter Asaas — PSP padrão self-service (doc 07 §1.1): REST v3, autenticação por
 * header {@code access_token: <api_key>}. 1ª implementação HTTP real da SPI
 * (destrava o desenvolvimento sem depender do sandbox Efí do fundador).
 *
 * <p>Fluxo do QR dinâmico: garante o customer (dedup por {@code externalReference} = id do
 * pagador) → cria a cobrança Pix (POST /payments) → busca o copia-e-cola (GET
 * /payments/{id}/pixQrCode). O identificador consultável ({@code QrResult.txid}) é o id
 * do payment, usado em {@link #fetchDocStatus} e casado no webhook (doc 06 §7).
 */
@ApplicationScoped
public class AsaasPixProvider implements PixProvider {

    private final String baseUrl;
    private final String webhookToken;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();

    @jakarta.inject.Inject
    public AsaasPixProvider(@ConfigProperty(name = "cobrazap.pix.asaas.base-url") String baseUrl,
                            @ConfigProperty(name = "cobrazap.pix.asaas.webhook-token") java.util.Optional<String> webhookToken) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.webhookToken = webhookToken.orElse("");
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    /** Conveniência para testes (sem token de webhook). */
    public AsaasPixProvider(String baseUrl) {
        this(baseUrl, java.util.Optional.empty());
    }

    @Override
    public String providerId() {
        return "asaas";
    }

    @Override
    public void healthCheck(PspCredentials credentials) {
        Response res = send("GET", "/myAccount", credentials.apiKey(), null);
        if (res.status() != 200) {
            throw new IllegalStateException("Asaas recusou a API key (HTTP " + res.status() + "): "
                    + res.shortBody());
        }
    }

    @Override
    public QrResult createDynamicQr(PspCredentials credentials, UUID chargeId, BigDecimal amount,
                                    PayerRef payer, Instant expiresAt) {
        String apiKey = credentials.apiKey();
        String customerId = ensureCustomer(apiKey, payer);

        LocalDate dueDate = expiresAt.atZone(ZoneId.of("America/Sao_Paulo")).toLocalDate();
        ObjectNode payment = json.createObjectNode();
        payment.put("customer", customerId);
        payment.put("billingType", "PIX");
        payment.put("value", amount.setScale(2, java.math.RoundingMode.HALF_UP)); // BigDecimal: preserva os centavos
        payment.put("dueDate", dueDate.toString());
        payment.put("externalReference", chargeId.toString());
        payment.put("description", "Cobrança " + chargeId);
        Response created = send("POST", "/payments", apiKey, payment);
        if (created.status() / 100 != 2) {
            throw new IllegalStateException("Asaas /payments falhou (HTTP " + created.status() + "): "
                    + created.shortBody());
        }
        String paymentId = created.parsed().path("id").asText(null);
        if (paymentId == null) {
            throw new IllegalStateException("Asaas /payments sem id no retorno: " + created.shortBody());
        }

        Response qr = send("GET", "/payments/" + paymentId + "/pixQrCode", apiKey, null);
        if (qr.status() / 100 != 2) {
            throw new IllegalStateException("Asaas pixQrCode falhou (HTTP " + qr.status() + "): "
                    + qr.shortBody());
        }
        String copyPaste = qr.parsed().path("payload").asText(null);
        if (copyPaste == null || copyPaste.isBlank()) {
            throw new IllegalStateException("Asaas pixQrCode sem payload: " + qr.shortBody());
        }
        return new QrResult(paymentId, copyPaste, expiresAt);
    }

    @Override
    public DocStatus fetchDocStatus(PspCredentials credentials, String txid) {
        Response res = send("GET", "/payments/" + txid, credentials.apiKey(), null);
        if (res.status() == 404) {
            return DocStatus.REMOVED;
        }
        if (res.status() / 100 != 2) {
            return DocStatus.UNKNOWN;
        }
        // Estados Asaas → domínio (doc 07 §1.4)
        return switch (res.parsed().path("status").asText("")) {
            case "RECEIVED", "CONFIRMED", "RECEIVED_IN_CASH" -> DocStatus.SETTLED;
            case "PENDING", "AWAITING_RISK_ANALYSIS", "OVERDUE" -> DocStatus.ACTIVE;
            case "REFUNDED", "REFUND_REQUESTED", "DELETED", "CHARGEBACK_REQUESTED" -> DocStatus.REMOVED;
            default -> DocStatus.UNKNOWN;
        };
    }

    @Override
    public void registerWebhook(PspCredentials credentials, String pixKey, String webhookUrl) {
        ObjectNode body = json.createObjectNode();
        body.put("name", "CobraZap Pix");
        body.put("url", webhookUrl);
        body.put("enabled", true);
        body.put("interrupted", false);
        body.put("sendType", "SEQUENTIALLY");
        if (!webhookToken.isBlank()) {
            body.put("authToken", webhookToken); // Asaas ecoa no header 'asaas-access-token' (doc 06 §7)
        }
        body.putArray("events").add("PAYMENT_RECEIVED").add("PAYMENT_CONFIRMED");
        Response res = send("POST", "/webhooks", credentials.apiKey(), body);
        if (res.status() / 100 != 2 && res.status() != 409) { // 409 = já registrado (idempotente)
            throw new IllegalStateException("Asaas /webhooks falhou (HTTP " + res.status() + "): "
                    + res.shortBody());
        }
    }

    /** Cria ou reaproveita o customer do pagador (dedup por externalReference). */
    private String ensureCustomer(String apiKey, PayerRef payer) {
        String ref = java.net.URLEncoder.encode(payer.externalId(), StandardCharsets.UTF_8);
        Response existing = send("GET", "/customers?externalReference=" + ref, apiKey, null);
        if (existing.status() / 100 == 2) {
            JsonNode data = existing.parsed().path("data");
            if (data.isArray() && !data.isEmpty()) {
                return data.get(0).path("id").asText();
            }
        }
        ObjectNode body = json.createObjectNode();
        body.put("name", payer.name());
        body.put("externalReference", payer.externalId());
        if (payer.document() != null && !payer.document().isBlank()) {
            body.put("cpfCnpj", payer.document());
        }
        Response created = send("POST", "/customers", apiKey, body);
        if (created.status() / 100 != 2) {
            throw new IllegalStateException("Asaas /customers falhou (HTTP " + created.status() + "): "
                    + created.shortBody() + " — o Asaas exige CPF/CNPJ do pagador para o QR dinâmico.");
        }
        return created.parsed().path("id").asText();
    }

    private Response send(String method, String path, String apiKey, ObjectNode body) {
        try {
            HttpRequest.Builder req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(20))
                    .header("access_token", apiKey == null ? "" : apiKey)
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "CobraZap");
            HttpRequest.BodyPublisher publisher = body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8);
            req.method(method, publisher);
            HttpResponse<String> res = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(res.statusCode(), res.body(), this.json);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Falha de rede ao falar com o Asaas: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Chamada ao Asaas interrompida", e);
        }
    }

    private record Response(int status, String rawBody, ObjectMapper mapper) {
        JsonNode parsed() {
            try {
                return rawBody == null || rawBody.isBlank()
                        ? mapper.createObjectNode() : mapper.readTree(rawBody);
            } catch (java.io.IOException e) {
                return mapper.createObjectNode();
            }
        }

        String shortBody() {
            if (rawBody == null) {
                return "";
            }
            return rawBody.length() > 300 ? rawBody.substring(0, 300) : rawBody;
        }
    }
}
