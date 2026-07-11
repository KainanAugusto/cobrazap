package br.com.cobrazap.messaging;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Adapter Meta Cloud API real (doc 07 §2) contra o Graph stubado em WireMock — valida a mecânica
 * (Bearer, template, id de retorno) sem WABA real. JUnit puro (o bean CDI é o {@link FakeMetaSender}).
 */
class MetaCloudSenderTest {

    static WireMockServer wm;
    MetaCloudSender sender;

    static final WhatsappSender.WhatsappCredentials CREDS =
            new WhatsappSender.WhatsappCredentials("tok-123", "WABA1", "PNID1");

    @BeforeAll
    static void start() {
        wm = new WireMockServer(options().dynamicPort());
        wm.start();
    }

    @AfterAll
    static void stop() {
        wm.stop();
    }

    @BeforeEach
    void setup() {
        wm.resetAll();
        sender = new MetaCloudSender(wm.baseUrl() + "/v21.0");
    }

    @Test
    void healthCheckPassesOn200() {
        wm.stubFor(get(urlPathEqualTo("/v21.0/PNID1"))
                .withHeader("Authorization", equalTo("Bearer tok-123"))
                .willReturn(okJson("{\"verified_name\":\"Academia\"}")));
        sender.healthCheck(CREDS); // não lança

        wm.resetAll();
        wm.stubFor(get(urlPathEqualTo("/v21.0/PNID1")).willReturn(aResponse().withStatus(401)));
        assertThrows(IllegalStateException.class, () -> sender.healthCheck(CREDS));
    }

    @Test
    void sendTemplateReturnsWaMessageId() {
        wm.stubFor(post(urlPathEqualTo("/v21.0/PNID1/messages"))
                .withHeader("Authorization", equalTo("Bearer tok-123"))
                .willReturn(okJson("{\"messages\":[{\"id\":\"wamid.ABC\"}]}")));

        var result = sender.sendTemplate(CREDS, "+5544999998888", "due_today",
                List.of("Ana", "R$ 150,00", "00020126-brcode"));

        assertEquals("wamid.ABC", result.waMessageId());
        // Corpo: template correto + destino sem '+' + parâmetros na ordem
        wm.verify(postRequestedFor(urlPathEqualTo("/v21.0/PNID1/messages"))
                .withRequestBody(matchingJsonPath("$.template.name", equalTo("due_today")))
                .withRequestBody(matchingJsonPath("$.to", equalTo("5544999998888")))
                .withRequestBody(matchingJsonPath("$.template.components[0].parameters[0].text",
                        equalTo("Ana"))));
    }

    @Test
    void sendFailureSurfacesStatus() {
        wm.stubFor(post(urlPathEqualTo("/v21.0/PNID1/messages"))
                .willReturn(aResponse().withStatus(400).withBody("{\"error\":{\"message\":\"bad template\"}}")));
        var ex = assertThrows(IllegalStateException.class, () ->
                sender.sendTemplate(CREDS, "+5544999998888", "x", List.of("a")));
        org.junit.jupiter.api.Assertions.assertTrue(ex.getMessage().contains("400"));
    }
}
