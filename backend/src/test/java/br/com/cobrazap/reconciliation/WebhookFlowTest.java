package br.com.cobrazap.reconciliation;

import br.com.cobrazap.billingengine.ChargeGenerationJob;
import br.com.cobrazap.dunning.DunningMaterializer;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Fase 3: PSP conectado → QR dinâmico assume (RN-039) → webhook liquida (RN-040)
 * → régua para (RN-031) → recibo agendado (RN-043) → replay não duplica.
 */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WebhookFlowTest {

    @Inject
    ChargeGenerationJob generationJob;

    @Inject
    DunningMaterializer materializer;

    String token;
    String chargeId;
    String txid;

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    private io.restassured.specification.RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    @Test
    @Order(0)
    void setupTenantWithPspAndContract() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia Webhook", "name", "Owner",
                        "email", "webhook@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register")
                .then().statusCode(200).extract().path("access_token");

        // PSP conectado (fake) — sem chave estática: prova que o dinâmico assume
        auth().body(Map.of("provider", "efi", "clientId", "sandbox-client-id",
                        "clientSecret", "s3cr3t", "pixKey", "webhook@teste.com"))
                .when().post("/api/v1/connections/psp")
                .then().statusCode(200).body("connected", equalTo(true));

        String planId = auth().body(Map.of("name", "Plano PSP", "amount", "200.00"))
                .when().post("/api/v1/plans").then().statusCode(200).extract().path("id");
        String payerId = auth().body(Map.of("name", "Paula Pix", "phone", "44 90000-1111"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id");
        auth().body(Map.of("payerId", payerId, "planId", planId,
                        "dueDay", Math.min(TODAY.getDayOfMonth(), 28),
                        "startDate", TODAY.minusMonths(1).toString()))
                .when().post("/api/v1/contracts").then().statusCode(200);
    }

    @Test
    @Order(1)
    void dynamicQrTakesOverInAssistedTask() {
        generationJob.runAll();
        materializer.runAll();

        chargeId = auth().when().get("/api/v1/charges")
                .then().statusCode(200).extract().path("[0].id");

        // Tarefa assistida usa o brcode DINÂMICO do provider (RN-039: PSP assume)
        auth().when().get("/api/v1/send-tasks")
                .then().statusCode(200)
                .body("[0].message_text", containsString("fake-brcode"));

        // Doc 06: detalhe da cobrança expõe active_pix
        txid = auth().when().get("/api/v1/charges/" + chargeId)
                .then().statusCode(200)
                .body("active_pix.txid", notNullValue())
                .extract().path("active_pix.txid");
    }

    @Test
    @Order(2)
    void webhookSettlesChargeAndStopsDunning() {
        String payload = """
                {"pix":[{"endToEndId":"E00000000202607100001","txid":"%s",
                         "valor":"200.00","horario":"2026-07-10T12:00:00-03:00"}]}
                """.formatted(txid);

        // Webhook é público (mTLS na borda) — sem Authorization
        given().contentType(ContentType.JSON).body(payload)
                .when().post("/webhooks/efi/pix")
                .then().statusCode(200);

        auth().when().get("/api/v1/charges/" + chargeId)
                .then().statusCode(200)
                .body("status", equalTo("paid"))
                .body("via", equalTo("pix_qr"))
                .body("amounts.paid", equalTo("200.00"));

        // RN-031: tarefas de cobrança sumiram; RN-043: recibo virou tarefa assistida
        auth().when().get("/api/v1/send-tasks")
                .then().statusCode(200)
                .body("size()", equalTo(1))
                .body("[0].template_key", equalTo("receipt"))
                .body("[0].message_text", containsString("Recebemos seu pagamento"));
    }

    @Test
    @Order(3)
    void webhookReplayDoesNotDuplicate() {
        String payload = """
                {"pix":[{"endToEndId":"E00000000202607100001","txid":"%s",
                         "valor":"200.00","horario":"2026-07-10T12:00:00-03:00"}]}
                """.formatted(txid);
        given().contentType(ContentType.JSON).body(payload)
                .when().post("/webhooks/efi/pix")
                .then().statusCode(200);

        // Valor pago inalterado — nenhuma baixa duplicada (RN-040)
        auth().when().get("/api/v1/charges/" + chargeId)
                .then().statusCode(200)
                .body("amounts.paid", equalTo("200.00"));
    }

    @Test
    @Order(4)
    void unknownTxidIsStoredForInvestigation() {
        given().contentType(ContentType.JSON)
                .body("{\"pix\":[{\"endToEndId\":\"E-DESCONHECIDO-1\",\"txid\":\"NAOEXISTE\",\"valor\":\"9.99\"}]}")
                .when().post("/webhooks/efi/pix")
                .then().statusCode(200); // nunca 500 — evento fica registrado p/ reconciliação
    }
}
