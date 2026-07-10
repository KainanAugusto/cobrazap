package br.com.cobrazap.billingengine;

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
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.startsWith;

/**
 * Fluxo completo do plano Grátis (Fase 2 — E0/E3):
 * contrato → geração idempotente (RN-010) → passo da régua vira tarefa assistida (RN-037)
 * → wa.me com Pix estático (RN-038/039) → baixa manual para a régua (RN-015/031).
 */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FreeFlowTest {

    @Inject
    ChargeGenerationJob generationJob;

    @Inject
    DunningMaterializer materializer;

    String token;
    String payerId;
    String contractId;
    String chargeId;
    String taskId;

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    private io.restassured.specification.RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    @Test
    @Order(0)
    void setupTenantWithPixKeyAndContractDueToday() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia Free Flow", "name", "Owner",
                        "email", "freeflow@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register")
                .then().statusCode(200).extract().path("access_token");

        // RN-039: chave Pix p/ BR Code estático
        auth().body(Map.of("pixStaticKey", "owner@freeflow.com.br"))
                .when().put("/api/v1/tenant/settings")
                .then().statusCode(200)
                .body("pix_static_key", equalTo("owner@freeflow.com.br"));

        String planId = auth().body(Map.of("name", "Plano Free", "amount", "119.90",
                        "finePct", "2.00", "interestPctMonth", "1.00"))
                .when().post("/api/v1/plans")
                .then().statusCode(200).extract().path("id");

        payerId = auth().body(Map.of("name", "Carlos Cliente", "phone", "44 91234-5678"))
                .when().post("/api/v1/payers")
                .then().statusCode(200).extract().path("id");

        // Vencimento HOJE (dia clampado a 28 — RN-002) → passo D0 materializa hoje
        int dueDay = Math.min(TODAY.getDayOfMonth(), 28);
        contractId = auth().body(Map.of("payerId", payerId, "planId", planId,
                        "dueDay", dueDay, "startDate", TODAY.minusMonths(1).toString()))
                .when().post("/api/v1/contracts")
                .then().statusCode(200).extract().path("id");
    }

    @Test
    @Order(1)
    void generationIsIdempotent() {
        generationJob.runAll();
        generationJob.runAll(); // RN-010: rodar 2x não duplica

        var charges = auth().when().get("/api/v1/charges")
                .then().statusCode(200)
                .body("size()", equalTo(1))
                .body("[0].status", equalTo(TODAY.getDayOfMonth() <= 28 ? "scheduled" : "scheduled"))
                .body("[0].description", containsString("Mensalidade"))
                .extract();
        chargeId = charges.path("[0].id");
    }

    @Test
    @Order(2)
    void dunningStepBecomesAssistedTask() {
        materializer.runAll();
        materializer.runAll(); // idempotente por cobrança+passo

        var tasks = auth().when().get("/api/v1/send-tasks")
                .then().statusCode(200)
                .body("size()", equalTo(1))
                .body("[0].payer.name", equalTo("Carlos Cliente"))
                .body("[0].template_key", equalTo("due_today"))
                .body("[0].message_text", containsString("Carlos"))              // {{nome}}
                .body("[0].message_text", containsString("119,90"))              // {{valor}}
                .body("[0].message_text", containsString("br.gov.bcb.pix"))      // {{pix}} RN-039
                .body("[0].wa_link", startsWith("https://wa.me/5544912345678?text="))
                .extract();
        taskId = tasks.path("[0].id");

        // Cobrança entrou na régua → issued (RN-014)
        auth().when().get("/api/v1/charges/" + chargeId)
                .then().statusCode(200).body("status", equalTo("issued"));
    }

    @Test
    @Order(3)
    void markSentAndUndo() {
        auth().when().post("/api/v1/send-tasks/" + taskId + "/mark-sent")
                .then().statusCode(200).body("tasks_marked", equalTo(1)); // RN-038

        auth().when().get("/api/v1/send-tasks")
                .then().statusCode(200).body("size()", equalTo(0));

        auth().when().post("/api/v1/send-tasks/" + taskId + "/unmark")
                .then().statusCode(200);
        auth().when().get("/api/v1/send-tasks")
                .then().statusCode(200).body("size()", equalTo(1));
    }

    @Test
    @Order(4)
    void manualSettleStopsDunning() {
        // Sem Idempotency-Key → 422 (doc 06)
        auth().body(Map.of("method", "pix"))
                .when().post("/api/v1/charges/" + chargeId + "/settle-manual")
                .then().statusCode(422);

        auth().header("Idempotency-Key", "settle-1")
                .body(Map.of("method", "pix"))
                .when().post("/api/v1/charges/" + chargeId + "/settle-manual")
                .then().statusCode(200)
                .body("status", equalTo("paid"))
                .body("dunning_tasks_canceled", equalTo(1)); // RN-031

        // Lista do dia esvazia; painel conta o pago
        auth().when().get("/api/v1/send-tasks")
                .then().statusCode(200).body("size()", equalTo(0));
        auth().when().get("/api/v1/dashboard/today")
                .then().statusCode(200)
                .body("paid_today", greaterThanOrEqualTo(1));

        // Baixa repetida → 409 charge-not-payable (RN-014)
        auth().header("Idempotency-Key", "settle-2")
                .body(Map.of("method", "pix"))
                .when().post("/api/v1/charges/" + chargeId + "/settle-manual")
                .then().statusCode(409);
    }

    @Test
    @Order(6)
    void upgradeCtaClickIsTracked() {
        // US-0.4: clique em CTA vira evento auditável (funil free→pago)
        auth().body(Map.of("event", "upgrade_cta.tasks_volume"))
                .when().post("/api/v1/track")
                .then().statusCode(200).body("tracked", equalTo(true));

        auth().body(Map.of("event", "EVENTO INVÁLIDO!"))
                .when().post("/api/v1/track")
                .then().statusCode(400);
    }

    @Test
    @Order(5)
    void oneOffChargeWorks() {
        auth().body(Map.of("payerId", payerId, "amount", "50.00",
                        "dueDate", TODAY.plusDays(5).toString(), "description", "Taxa de matrícula"))
                .when().post("/api/v1/charges")
                .then().statusCode(200)
                .body("kind", equalTo("oneoff"))
                .body("amounts.total_due_today", equalTo("50.00"));
    }
}
