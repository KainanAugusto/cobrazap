package br.com.cobrazap.pix;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;

/**
 * Gerador local de Pix BR Code ESTÁTICO com valor (RN-039) — padrão EMV®-QRCPS/BCB.
 * Sem PSP: o "copia e cola" sai da chave Pix do tenant. Conciliação é manual (RN-015).
 */
public final class StaticBrCode {

    private StaticBrCode() {
    }

    /**
     * @param pixKey  chave Pix do recebedor (CPF/CNPJ dígitos, e-mail, +55… ou EVP)
     * @param amount  valor exato da cobrança (> 0)
     * @param merchantName nome do recebedor (truncado em 25, sem acentos)
     * @param merchantCity cidade (truncada em 15, sem acentos)
     * @param txid    referência livre (a–z A–Z 0–9, máx. 25; "***" se nula)
     */
    public static String generate(String pixKey, BigDecimal amount,
                                  String merchantName, String merchantCity, String txid) {
        if (pixKey == null || pixKey.isBlank()) {
            throw new IllegalArgumentException("Chave Pix obrigatória (RN-039).");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Valor deve ser positivo.");
        }

        String gui = tlv("00", "br.gov.bcb.pix") + tlv("01", pixKey.trim());
        String ref = txid == null || txid.isBlank() ? "***"
                : txid.replaceAll("[^a-zA-Z0-9]", "").substring(0, Math.min(25, txid.replaceAll("[^a-zA-Z0-9]", "").length()));

        String payload = tlv("00", "01")                              // payload format
                + tlv("26", gui)                                      // merchant account info (Pix)
                + tlv("52", "0000")                                   // merchant category
                + tlv("53", "986")                                    // moeda BRL
                + tlv("54", amount.setScale(2).toPlainString())       // valor
                + tlv("58", "BR")
                + tlv("59", ascii(merchantName, 25))
                + tlv("60", ascii(merchantCity, 15))
                + tlv("62", tlv("05", ref))                           // txid de referência
                + "6304";                                             // CRC placeholder
        return payload + crc16(payload);
    }

    private static String tlv(String id, String value) {
        if (value.length() > 99) {
            throw new IllegalArgumentException("Campo EMV " + id + " excede 99 caracteres.");
        }
        return id + String.format("%02d", value.length()) + value;
    }

    /** Remove acentos/caracteres fora do ASCII visível e trunca (exigência EMV). */
    static String ascii(String raw, int max) {
        String base = raw == null || raw.isBlank() ? "N/A" : raw;
        String normalized = Normalizer.normalize(base, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^\\x20-\\x7E]", "")
                .trim();
        if (normalized.isEmpty()) {
            normalized = "N/A";
        }
        return normalized.substring(0, Math.min(max, normalized.length()));
    }

    /** CRC16-CCITT-FALSE (poly 0x1021, init 0xFFFF) — anexo do manual BCB. */
    static String crc16(String payload) {
        int crc = 0xFFFF;
        for (byte b : payload.getBytes(StandardCharsets.UTF_8)) {
            crc ^= (b & 0xFF) << 8;
            for (int i = 0; i < 8; i++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
                crc &= 0xFFFF;
            }
        }
        return String.format("%04X", crc);
    }
}
