package br.com.cobrazap.messaging;

import io.quarkus.test.Mock;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.List;

/**
 * Mock da SPI de envio nos flow tests — não faz HTTP e registra o que "enviou". O adapter HTTP
 * real (Meta Cloud API) é exercido em {@link MetaCloudSenderTest} (WireMock, sem CDI).
 * Token válido = começa com "sandbox".
 */
@Mock
@ApplicationScoped
public class FakeMetaSender extends MetaCloudSender {

    public record Sent(String to, String template, List<String> params) {
    }

    public final List<Sent> sends = new ArrayList<>();
    public boolean failNext = false;

    public FakeMetaSender() {
        super("http://meta.fake/v21.0");
    }

    @Override
    public void healthCheck(WhatsappCredentials credentials) {
        if (credentials.accessToken() == null || !credentials.accessToken().startsWith("sandbox")) {
            throw new IllegalStateException("token inválido (fake)");
        }
    }

    @Override
    public SendResult sendTemplate(WhatsappCredentials credentials, String toE164,
                                   String templateName, List<String> bodyParams) {
        if (failNext) {
            failNext = false;
            throw new IllegalStateException("falha simulada de envio");
        }
        sends.add(new Sent(toE164, templateName, List.copyOf(bodyParams)));
        return new SendResult("wamid.FAKE" + sends.size());
    }
}
