package br.com.cobrazap.pix;

import io.quarkus.test.Mock;
import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Mock da SPI nos testes (doc 09 §4) — substitui o adapter Efí até o sandbox existir. */
@Mock
@ApplicationScoped
public class FakeEfiProvider extends EfiPixProvider {

    @Override
    public void healthCheck(PspCredentials credentials) {
        if (!"sandbox-client-id".equals(credentials.clientId())) {
            throw new IllegalStateException("Credenciais inválidas (fake)");
        }
    }

    @Override
    public QrResult createDynamicQr(PspCredentials credentials, UUID chargeId, BigDecimal amount,
                                    String payerName, Instant expiresAt) {
        return new QrResult("FAKE" + chargeId.toString().replace("-", "").substring(0, 22),
                "00020126fake-brcode-" + amount.toPlainString(), expiresAt);
    }

    @Override
    public DocStatus fetchDocStatus(PspCredentials credentials, String txid) {
        return DocStatus.ACTIVE;
    }

    @Override
    public void registerWebhook(PspCredentials credentials, String pixKey, String webhookUrl) {
        // no-op
    }
}
