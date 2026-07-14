package br.com.cobrazap.messaging;

import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

/**
 * Adapter Resend (doc 07 §3) — POST https://api.resend.com/emails, Bearer com a API key.
 * Sem chave configurada, degrada para log (dev) — e-mail nunca é caminho crítico do MVP.
 *
 * TODO(resend-api-key): criar conta Resend + domínio `mail.cobrazap.com.br` com SPF/DKIM/DMARC
 *  (doc 07 §3) e injetar RESEND_API_KEY em produção; validar supressão de bounces.
 */
@ApplicationScoped
public class ResendEmailSender implements EmailSender {

    private static final Logger LOG = Logger.getLogger(ResendEmailSender.class);

    private final String apiKey;
    private final String from;
    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();

    @jakarta.inject.Inject
    public ResendEmailSender(
            @ConfigProperty(name = "cobrazap.email.resend-api-key") Optional<String> apiKey,
            @ConfigProperty(name = "cobrazap.email.from", defaultValue = "CobraZap <avisos@mail.cobrazap.com.br>") String from,
            @ConfigProperty(name = "cobrazap.email.resend-base-url", defaultValue = "https://api.resend.com") String baseUrl) {
        this.apiKey = apiKey.filter(k -> !k.isBlank()).orElse(null);
        this.from = from;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    @Override
    public void send(String toEmail, String subject, String bodyText) {
        if (apiKey == null) {
            LOG.infof("email (dev, sem RESEND_API_KEY): to=%s subject=%s", toEmail, subject);
            return;
        }
        try {
            String payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                    java.util.Map.of("from", from, "to", java.util.List.of(toEmail),
                            "subject", subject, "text", bodyText));
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/emails"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                LOG.warnf("resend falhou (HTTP %d): %s", res.statusCode(),
                        res.body() == null ? "" : res.body().substring(0, Math.min(200, res.body().length())));
            }
        } catch (java.io.IOException e) {
            LOG.warnf("resend indisponível: %s", e.getMessage()); // e-mail não é caminho crítico
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
