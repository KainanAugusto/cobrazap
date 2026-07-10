package br.com.cobrazap.pix;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * SPI de PSP Pix (doc 07 §1.2, ADR-4): Efí no MVP, Asaas na v1.1.
 * Fase 3 cobre QR dinâmico + webhooks; métodos de Pix Automático (rec/cobr) entram na Fase 5.
 */
public interface PixProvider {

    /** Identificador do provider ('efi', 'asaas'). */
    String providerId();

    /** Testa credenciais (OAuth/mTLS) — usado no onboarding e no health da conexão. */
    void healthCheck(PspCredentials credentials);

    /** Emite QR dinâmico (cob) para uma cobrança; copia-e-cola = brcode (RN-012: valor do dia). */
    QrResult createDynamicQr(PspCredentials credentials, UUID chargeId, BigDecimal amount,
                             String payerName, Instant expiresAt);

    /** Consulta status de um documento no PSP (reconciliação diária, RN-040). */
    DocStatus fetchDocStatus(PspCredentials credentials, String txid);

    /** Registra a URL de webhook da chave Pix do tenant no PSP. */
    void registerWebhook(PspCredentials credentials, String pixKey, String webhookUrl);

    record PspCredentials(String clientId, String clientSecret, String certP12Base64, String pixKey) {
    }

    record QrResult(String txid, String copyPaste, Instant expiresAt) {
    }

    enum DocStatus { ACTIVE, SETTLED, EXPIRED, REMOVED, UNKNOWN }
}
