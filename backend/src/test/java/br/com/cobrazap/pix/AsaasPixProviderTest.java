package br.com.cobrazap.pix;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Adapter Asaas HTTP real (doc 07 §1.1) contra a REST v3 stubada em WireMock — valida a
 * mecânica sem depender do sandbox Asaas. Roda como JUnit puro (sem CDI) para instanciar o
 * provider real; nos flow tests o {@link FakeAsaasProvider} substitui o bean.
 */
class AsaasPixProviderTest {

    static WireMockServer wm;
    AsaasPixProvider provider;

    static final PixProvider.PspCredentials CREDS =
            PixProvider.PspCredentials.asaas("sandbox-key", "loja@teste.com");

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
        provider = new AsaasPixProvider(wm.baseUrl() + "/v3");
    }

    @Test
    void healthCheckPassesOn200AndFailsOtherwise() {
        wm.stubFor(get(urlPathEqualTo("/v3/myAccount"))
                .withHeader("access_token", equalTo("sandbox-key"))
                .willReturn(okJson("{\"name\":\"Loja\"}")));
        provider.healthCheck(CREDS); // não lança

        wm.resetAll();
        wm.stubFor(get(urlPathEqualTo("/v3/myAccount"))
                .willReturn(aResponse().withStatus(401).withBody("{\"errors\":[{\"code\":\"invalid_token\"}]}")));
        assertThrows(IllegalStateException.class, () -> provider.healthCheck(CREDS));
    }

    @Test
    void createDynamicQrEnsuresCustomerCreatesPaymentAndReturnsPayload() {
        UUID chargeId = UUID.randomUUID();
        // customer novo (busca vazia → cria)
        wm.stubFor(get(urlPathEqualTo("/v3/customers")).willReturn(okJson("{\"data\":[]}")));
        wm.stubFor(post(urlPathEqualTo("/v3/customers")).willReturn(okJson("{\"id\":\"cus_1\"}")));
        wm.stubFor(post(urlPathEqualTo("/v3/payments")).willReturn(okJson("{\"id\":\"pay_1\",\"status\":\"PENDING\"}")));
        wm.stubFor(get(urlPathEqualTo("/v3/payments/pay_1/pixQrCode"))
                .willReturn(okJson("{\"payload\":\"00020126-brcode-real\",\"expirationDate\":\"2026-08-10 23:59:59\"}")));

        var qr = provider.createDynamicQr(CREDS, chargeId, new BigDecimal("149.90"),
                new PixProvider.PayerRef("payer-1", "Cliente Teste", "12345678909"),
                Instant.now().plus(30, ChronoUnit.DAYS));

        assertEquals("pay_1", qr.txid(), "txid carrega o payment id consultável no Asaas");
        assertEquals("00020126-brcode-real", qr.copyPaste());
    }

    @Test
    void createDynamicQrReusesExistingCustomer() {
        wm.stubFor(get(urlPathEqualTo("/v3/customers"))
                .willReturn(okJson("{\"data\":[{\"id\":\"cus_existente\"}]}")));
        wm.stubFor(post(urlPathEqualTo("/v3/payments")).willReturn(okJson("{\"id\":\"pay_2\"}")));
        wm.stubFor(get(urlPathEqualTo("/v3/payments/pay_2/pixQrCode"))
                .willReturn(okJson("{\"payload\":\"brcode-2\"}")));

        var qr = provider.createDynamicQr(CREDS, UUID.randomUUID(), new BigDecimal("10.00"),
                new PixProvider.PayerRef("payer-2", "Outro", "12345678909"), Instant.now());

        assertEquals("pay_2", qr.txid());
        // Não deve ter criado customer (a busca já achou um)
        wm.verify(0, com.github.tomakehurst.wiremock.client.WireMock
                .postRequestedFor(urlPathEqualTo("/v3/customers")));
    }

    @Test
    void fetchDocStatusMapsAsaasStates() {
        wm.stubFor(get(urlPathEqualTo("/v3/payments/pay_paid")).willReturn(okJson("{\"status\":\"RECEIVED\"}")));
        wm.stubFor(get(urlPathEqualTo("/v3/payments/pay_open")).willReturn(okJson("{\"status\":\"PENDING\"}")));
        wm.stubFor(get(urlPathEqualTo("/v3/payments/pay_gone")).willReturn(aResponse().withStatus(404)));

        assertEquals(PixProvider.DocStatus.SETTLED, provider.fetchDocStatus(CREDS, "pay_paid"));
        assertEquals(PixProvider.DocStatus.ACTIVE, provider.fetchDocStatus(CREDS, "pay_open"));
        assertEquals(PixProvider.DocStatus.REMOVED, provider.fetchDocStatus(CREDS, "pay_gone"));
    }

    @Test
    void healthCheckErrorSurfacesAsaasBody() {
        wm.stubFor(get(urlPathEqualTo("/v3/myAccount"))
                .willReturn(aResponse().withStatus(401).withBody("invalid api key")));
        var ex = assertThrows(IllegalStateException.class, () -> provider.healthCheck(CREDS));
        assertTrue(ex.getMessage().contains("401"), "erro deve carregar o status do PSP");
    }
}
