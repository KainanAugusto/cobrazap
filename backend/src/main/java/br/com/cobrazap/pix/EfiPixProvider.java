package br.com.cobrazap.pix;

import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Adapter Efí (doc 07 §1.2) — opção avançada (OAuth mTLS + /v2/cob + webhooks).
 * Entra depois do Asaas, como 2º adapter validando a abstração da SPI (doc 07 §1.3).
 * A implementação HTTP real depende do sandbox Efí do fundador (doc 09 §1: conta +
 * certificado P12). Testes usam mock da SPI até lá (doc 09 §4).
 */
@ApplicationScoped
public class EfiPixProvider implements PixProvider {

    private static final String PENDING =
            "Adapter Efí (avançado) em homologação — use Asaas ou configure o sandbox Efí (doc 09 §1).";

    @Override
    public String providerId() {
        return "efi";
    }

    @Override
    public void healthCheck(PspCredentials credentials) {
        throw new UnsupportedOperationException(PENDING);
    }

    @Override
    public QrResult createDynamicQr(PspCredentials credentials, UUID chargeId, BigDecimal amount,
                                    PayerRef payer, Instant expiresAt) {
        throw new UnsupportedOperationException(PENDING);
    }

    @Override
    public DocStatus fetchDocStatus(PspCredentials credentials, String txid) {
        throw new UnsupportedOperationException(PENDING);
    }

    @Override
    public void registerWebhook(PspCredentials credentials, String pixKey, String webhookUrl) {
        throw new UnsupportedOperationException(PENDING);
    }
}
