package br.com.cobrazap.reporting;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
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
import static org.junit.jupiter.api.Assertions.assertEquals;

/** E7 (doc 06 §6): visão mensal (US-7.3) e exportações CSV (também RN-053/portabilidade). */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ReportsFlowTest {

    String token;
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    private io.restassured.specification.RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    @Test
    @Order(0)
    void setup() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia Report", "name", "Owner",
                        "email", "report@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register").then().statusCode(200).extract().path("access_token");
        String payerId = auth().body(Map.of("name", "Rita Relatório", "phone", "44 95555-0000"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id");
        String chargeId = auth().body(Map.of("payerId", payerId, "amount", "300.00",
                        "dueDate", TODAY.toString(), "description", "Mês cheio"))
                .when().post("/api/v1/charges").then().statusCode(200).extract().path("id");
        auth().header("Idempotency-Key", "rep-1").body(Map.of("method", "pix"))
                .when().post("/api/v1/charges/" + chargeId + "/settle-manual").then().statusCode(200);
    }

    @Test
    @Order(1)
    void monthlyShowsExpectedAndReceived() {
        auth().when().get("/api/v1/dashboard/monthly?month=" + TODAY.toString().substring(0, 7))
                .then().statusCode(200)
                .body("month", equalTo(TODAY.toString().substring(0, 7)))
                .body("summary.expected", equalTo("300.00"))
                .body("summary.received", equalTo("300.00"))
                .body("evolution.size()", equalTo(6));
    }

    @Test
    @Order(2)
    void csvExportsChargesAndPayments() {
        String charges = auth().when().get("/api/v1/reports/charges.csv")
                .then().statusCode(200)
                .header("Content-Disposition", containsString("charges.csv"))
                .extract().asString();
        org.junit.jupiter.api.Assertions.assertTrue(charges.startsWith("pagador,"),
                "cabeçalho CSV esperado");
        org.junit.jupiter.api.Assertions.assertTrue(charges.contains("Rita Relatório"));

        auth().when().get("/api/v1/reports/payments.csv")
                .then().statusCode(200)
                .body(containsString("300.00"));
    }

    @Test
    @Order(3)
    void csvEscapesFormulaInjection() {
        assertEquals("'=SOMA(A1)", ReportsResource.escape("=SOMA(A1)"));
        assertEquals("\"a,b\"", ReportsResource.escape("a,b"));
    }
}
