package br.com.cobrazap.shared;

import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM para colunas sensíveis (doc 08 §3): credenciais PSP/WhatsApp.
 * Chave-mestra via env (SOPS+age em prod); `keyId` acompanha o dado p/ rotação semestral.
 * Formato do blob: [12 bytes IV][ciphertext+tag].
 */
@ApplicationScoped
public class CryptoService {

    public static final String CURRENT_KEY_ID = "k1";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public CryptoService(@ConfigProperty(name = "cobrazap.crypto.master-key") String base64Key) {
        byte[] raw = Base64.getDecoder().decode(base64Key);
        if (raw.length != 32) {
            throw new IllegalStateException("cobrazap.crypto.master-key deve ter 32 bytes (base64) — doc 08 §3");
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    public byte[] encrypt(String plaintext) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] blob = new byte[IV_BYTES + encrypted.length];
            System.arraycopy(iv, 0, blob, 0, IV_BYTES);
            System.arraycopy(encrypted, 0, blob, IV_BYTES, encrypted.length);
            return blob;
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao cifrar credencial", e);
        }
    }

    public String decrypt(byte[] blob) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES));
            byte[] plain = cipher.doFinal(blob, IV_BYTES, blob.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao decifrar credencial (chave-mestra correta?)", e);
        }
    }
}
