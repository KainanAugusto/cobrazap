package br.com.cobrazap.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * Adapter da Meta Cloud API (doc 07 §2) — Graph API, autenticação Bearer com o token do tenant.
 * Envia templates aprovados (categoria utility). Mesma abordagem de {@code AsaasPixProvider}:
 * JDK HttpClient + base URL por config; o número/token do tenant vêm em cada chamada.
 */
@ApplicationScoped
public class MetaCloudSender implements WhatsappSender {

    private final String graphBaseUrl;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();

    @jakarta.inject.Inject
    public MetaCloudSender(@ConfigProperty(name = "cobrazap.whatsapp.graph-base-url") String graphBaseUrl) {
        this.graphBaseUrl = graphBaseUrl.endsWith("/")
                ? graphBaseUrl.substring(0, graphBaseUrl.length() - 1) : graphBaseUrl;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public String providerId() {
        return "meta_cloud";
    }

    @Override
    public void healthCheck(WhatsappCredentials credentials) {
        Response res = send("GET", "/" + credentials.phoneNumberId() + "?fields=verified_name",
                credentials.accessToken(), null);
        if (res.status() != 200) {
            throw new IllegalStateException("Meta recusou o número/token (HTTP " + res.status() + "): "
                    + res.shortBody());
        }
    }

    @Override
    public SendResult sendTemplate(WhatsappCredentials credentials, String toE164,
                                   String templateName, List<String> bodyParams) {
        ObjectNode body = json.createObjectNode();
        body.put("messaging_product", "whatsapp");
        body.put("to", toE164.replace("+", ""));
        body.put("type", "template");
        ObjectNode template = body.putObject("template");
        template.put("name", templateName);
        template.putObject("language").put("code", "pt_BR");
        ArrayNode components = template.putArray("components");
        ObjectNode bodyComp = components.addObject();
        bodyComp.put("type", "body");
        ArrayNode params = bodyComp.putArray("parameters");
        for (String p : bodyParams) {
            ObjectNode param = params.addObject();
            param.put("type", "text");
            param.put("text", p == null ? "" : p);
        }

        Response res = send("POST", "/" + credentials.phoneNumberId() + "/messages",
                credentials.accessToken(), body);
        if (res.status() / 100 != 2) {
            throw new IllegalStateException("Meta /messages falhou (HTTP " + res.status() + "): "
                    + res.shortBody());
        }
        String waId = res.parsed().path("messages").path(0).path("id").asText(null);
        if (waId == null) {
            throw new IllegalStateException("Meta /messages sem id no retorno: " + res.shortBody());
        }
        return new SendResult(waId);
    }

    private Response send(String method, String path, String token, ObjectNode body) {
        try {
            HttpRequest.Builder req = HttpRequest.newBuilder()
                    .uri(URI.create(graphBaseUrl + path))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + (token == null ? "" : token))
                    .header("Content-Type", "application/json");
            HttpRequest.BodyPublisher publisher = body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8);
            req.method(method, publisher);
            HttpResponse<String> res = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(res.statusCode(), res.body(), json);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Falha de rede ao falar com a Meta: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Chamada à Meta interrompida", e);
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
