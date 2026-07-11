package br.com.cobrazap.pix;

import io.quarkus.test.Mock;
import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Mock da SPI Asaas (provider padrão) nos flow tests — não faz HTTP.
 * O adapter HTTP real é exercido em {@link AsaasPixProviderTest} (WireMock, sem CDI).
 * Credencial válida = api key começando com "sandbox".
 */
@Mock
@ApplicationScoped
public class FakeAsaasProvider extends AsaasPixProvider {

    public FakeAsaasProvider() {
        super("http://asaas.fake/v3"); // nunca chamado: todos os métodos são sobrescritos
    }

    @Override
    public void healthCheck(PspCredentials credentials) {
        if (credentials.apiKey() == null || !credentials.apiKey().startsWith("sandbox")) {
            throw new IllegalStateException("API key inválida (fake)");
        }
    }

    @Override
    public QrResult createDynamicQr(PspCredentials credentials, UUID chargeId, BigDecimal amount,
                                    PayerRef payer, Instant expiresAt) {
        return new QrResult("pay_" + chargeId.toString().replace("-", "").substring(0, 18),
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
