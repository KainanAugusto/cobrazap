package br.com.cobrazap.pix;

import br.com.cobrazap.shared.CryptoService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Cifra/decifra do blob JSON de credenciais do PSP (doc 05/08 §3), único ponto de
 * (de)serialização — usado por PspConnectionResource, QrService e ReconciliationJob.
 * O blob é flexível por provider (Asaas: apiKey; Efí: clientId/secret/certP12).
 */
@ApplicationScoped
public class PspCredentialsCodec {

    @Inject
    CryptoService crypto;

    @Inject
    ObjectMapper json;

    public byte[] encrypt(PixProvider.PspCredentials credentials) {
        try {
            return crypto.encrypt(json.writeValueAsString(credentials));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public PixProvider.PspCredentials decrypt(PspConnection conn) {
        try {
            return json.readValue(crypto.decrypt(conn.credentialsEnc), PixProvider.PspCredentials.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
