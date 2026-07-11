package br.com.cobrazap.messaging;

import br.com.cobrazap.catalog.Payer;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fase 4: webhook Meta (verify + statuses + inbound + opt-out) e fila de respostas (RN-033/034/035/036). */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MetaWebhookFlowTest {

    String token;
    UUID tenantId;
    UUID payerId;

    private io.restassured.specification.RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    @Test
    @Order(0)
    void setup() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia WH", "name", "Owner",
                        "email", "wh@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register").then().statusCode(200).extract().path("access_token");
        auth().body(Map.of("phoneE164", "+5544990001111", "wabaId", "WABA-WH",
                        "phoneNumberId", "PNID-WH", "accessToken", "sandbox-meta-token"))
                .when().post("/api/v1/connections/whatsapp").then().statusCode(200);
        payerId = UUID.fromString(auth().body(Map.of("name", "Bruno Reply", "phone", "44 97777-0000"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id"));
        tenantId = QuarkusTransaction.requiringNew().call(
                () -> br.com.cobrazap.tenancy.AppUser.findActiveByEmail("wh@teste.com").tenantId);
    }

    @Test
    @Order(1)
    void verifyHandshake() {
        given().when().get("/webhooks/meta?hub.mode=subscribe&hub.verify_token=cobrazap-dev-verify"
                        + "&hub.challenge=chal-123")
                .then().statusCode(200).body(equalTo("chal-123"));
        // token errado → 403
        given().when().get("/webhooks/meta?hub.mode=subscribe&hub.verify_token=errado&hub.challenge=x")
                .then().statusCode(403);
    }

    @Test
    @Order(2)
    void statusUpdatesDelivery() {
        // Semeia um envio outbound com wa_message_id conhecido
        QuarkusTransaction.requiringNew().run(() -> {
            MessageLog log = new MessageLog();
            log.id = UUID.randomUUID();
            log.tenantId = tenantId;
            log.payerId = payerId;
            log.channel = "whatsapp";
            log.delivery = "queued";
            log.waMessageId = "wamid.STATUS1";
            log.persist();
        });

        String payload = """
                {"entry":[{"changes":[{"value":{"metadata":{"phone_number_id":"PNID-WH"},
                  "statuses":[{"id":"wamid.STATUS1","status":"delivered"}]}}]}]}
                """;
        given().contentType(ContentType.JSON).body(payload)
                .when().post("/webhooks/meta").then().statusCode(200);

        String delivery = QuarkusTransaction.requiringNew().call(() ->
                ((MessageLog) MessageLog.find("waMessageId", "wamid.STATUS1").firstResult()).delivery);
        assertEquals("delivered", delivery, "status do webhook atualiza message_log.delivery (RN-036)");
    }

    @Test
    @Order(3)
    void inboundBecomesReply() {
        String payload = """
                {"entry":[{"changes":[{"value":{"metadata":{"phone_number_id":"PNID-WH"},
                  "messages":[{"id":"wamid.IN1","from":"5544977770000","text":{"body":"posso pagar sexta?"}}]}}]}]}
                """;
        given().contentType(ContentType.JSON).body(payload)
                .when().post("/webhooks/meta").then().statusCode(200);

        auth().when().get("/api/v1/replies").then().statusCode(200)
                .body("size()", equalTo(1))
                .body("[0].body", equalTo("posso pagar sexta?"));
    }

    @Test
    @Order(4)
    void handlePromiseSilencesQueue() {
        String replyId = auth().when().get("/api/v1/replies").then().statusCode(200).extract().path("[0].id");
        auth().body(Map.of("resolution", "promise", "promiseDate", LocalDate.now().plusDays(3).toString()))
                .when().post("/api/v1/replies/" + replyId + "/handle")
                .then().statusCode(200).body("status", equalTo("handled_promise"));

        boolean silenced = QuarkusTransaction.requiringNew().call(() ->
                PayerReply.hasActivePromise(tenantId, payerId, LocalDate.now()));
        assertTrue(silenced, "promessa em aberto silencia a régua do pagador (RN-035)");

        // fila esvazia (nada mais pendente)
        auth().when().get("/api/v1/replies").then().statusCode(200).body("size()", equalTo(0));
    }

    @Test
    @Order(5)
    void inboundStopOptsOut() {
        String payload = """
                {"entry":[{"changes":[{"value":{"metadata":{"phone_number_id":"PNID-WH"},
                  "messages":[{"id":"wamid.IN2","from":"5544977770000","text":{"body":"PARAR"}}]}}]}]}
                """;
        given().contentType(ContentType.JSON).body(payload)
                .when().post("/webhooks/meta").then().statusCode(200);

        boolean optedOut = QuarkusTransaction.requiringNew().call(() ->
                ((Payer) Payer.findById(payerId)).waOptOut);
        assertTrue(optedOut, "\"PARAR\" tira o pagador do canal (RN-033)");
        // "PARAR" não vira resposta na fila
        auth().when().get("/api/v1/replies").then().statusCode(200).body("size()", equalTo(0));
    }
}
