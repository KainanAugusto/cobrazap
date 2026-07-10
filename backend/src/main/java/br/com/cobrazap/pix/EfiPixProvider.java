package br.com.cobrazap.pix;

import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Adapter Efí (doc 07 §1.2) — OAuth mTLS + /v2/cob + webhooks.
 * Estado atual: esqueleto da Fase 3. A implementação HTTP real entra com o
 * sandbox Efí do fundador (pré-requisito do doc 09 §1: conta criada + credenciais
 * da aplicação Pix). Testes usam mock da SPI até lá (doc 09 §4: WireMock nos adapters).
 */
@ApplicationScoped
public class EfiPixProvider implements PixProvider {

    private static final String PENDING =
            "Adapter Efí em homologação — conecte quando o sandbox estiver configurado (doc 09 §1).";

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
                                    String payerName, Instant expiresAt) {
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
