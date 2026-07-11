package br.com.cobrazap.messaging;

import br.com.cobrazap.shared.CryptoService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.IOException;
import java.io.UncheckedIOException;

/** Cifra/decifra do token da conexão WhatsApp (doc 08 §3) — connect/test e o sender job. */
@ApplicationScoped
public class WhatsappCredentialsCodec {

    @Inject
    CryptoService crypto;

    @Inject
    ObjectMapper json;

    public byte[] encrypt(WhatsappSender.WhatsappCredentials credentials) {
        try {
            return crypto.encrypt(json.writeValueAsString(credentials));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public WhatsappSender.WhatsappCredentials decrypt(WhatsappConnection conn) {
        try {
            return json.readValue(crypto.decrypt(conn.credentialsEnc),
                    WhatsappSender.WhatsappCredentials.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
