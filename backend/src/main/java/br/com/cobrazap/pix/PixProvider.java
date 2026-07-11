package br.com.cobrazap.pix;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * SPI de PSP Pix (doc 07 §1.3, ADR-4): Asaas é o padrão self-service (API key);
 * Efí é a opção avançada (mTLS). Fase 3 cobre QR dinâmico + webhooks; métodos de
 * Pix Automático (recorrência/cobrança recorrente) entram na Fase 5.
 */
public interface PixProvider {

    /** Identificador do provider ('asaas', 'efi'). */
    String providerId();

    /** Testa credenciais (Asaas: GET /myAccount; Efí: OAuth/mTLS) — onboarding e health da conexão. */
    void healthCheck(PspCredentials credentials);

    /** Emite QR dinâmico para uma cobrança; copia-e-cola = brcode (RN-012: valor do dia). */
    QrResult createDynamicQr(PspCredentials credentials, UUID chargeId, BigDecimal amount,
                             PayerRef payer, Instant expiresAt);

    /** Consulta status de um documento no PSP (reconciliação diária, RN-040). */
    DocStatus fetchDocStatus(PspCredentials credentials, String txid);

    /** Registra a URL de webhook do tenant no PSP. */
    void registerWebhook(PspCredentials credentials, String pixKey, String webhookUrl);

    /**
     * Credenciais por provider — blob JSON flexível cifrado em credentials_enc (doc 05):
     * Asaas usa só {@code apiKey}; Efí usa {@code clientId}/{@code clientSecret}/{@code certP12Base64}.
     */
    record PspCredentials(String apiKey, String clientId, String clientSecret,
                          String certP12Base64, String pixKey) {

        public static PspCredentials asaas(String apiKey, String pixKey) {
            return new PspCredentials(apiKey, null, null, null, pixKey);
        }

        public static PspCredentials efi(String clientId, String clientSecret,
                                         String certP12Base64, String pixKey) {
            return new PspCredentials(null, clientId, clientSecret, certP12Base64, pixKey);
        }
    }

    /**
     * Identidade do pagador para o PSP. {@code externalId} = id do pagador no CobraZap
     * (usado como externalReference para deduplicar o customer no Asaas); {@code document}
     * = CPF/CNPJ (obrigatório para criar customer no Asaas).
     */
    record PayerRef(String externalId, String name, String document) {
    }

    /** {@code txid} carrega o identificador consultável no PSP: payment id no Asaas, txid Pix no Efí. */
    record QrResult(String txid, String copyPaste, Instant expiresAt) {
    }

    enum DocStatus { ACTIVE, SETTLED, EXPIRED, REMOVED, UNKNOWN }
}
