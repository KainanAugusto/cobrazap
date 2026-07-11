package br.com.cobrazap.catalog;

import io.quarkus.narayana.jta.QuarkusTransaction;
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
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * LGPD — direitos do titular (doc 08 §2): exportação (acesso/portabilidade) e anonimização com
 * conflito de retenção (mantém os fatos financeiros, apaga a PII e o conteúdo das mensagens).
 */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LgpdFlowTest {

    String token;
    String payerId;
    String chargeId;
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    private io.restassured.specification.RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    @Test
    @Order(0)
    void setup() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia LGPD", "name", "Owner",
                        "email", "lgpd@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register").then().statusCode(200).extract().path("access_token");
        payerId = auth().body(Map.of("name", "Fulano Titular", "phone", "44 96666-0000",
                        "email", "fulano@cliente.com", "document", "39053344705"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id");
        // Cobrança avulsa vencida = fato financeiro que deve sobreviver à anonimização
        chargeId = auth().body(Map.of("payerId", payerId, "amount", "199.90",
                        "dueDate", TODAY.toString(), "description", "Plano teste"))
                .when().post("/api/v1/charges").then().statusCode(200).extract().path("id");
        auth().header("Idempotency-Key", "lgpd-1").body(Map.of("method", "pix"))
                .when().post("/api/v1/charges/" + chargeId + "/settle-manual").then().statusCode(200);
    }

    @Test
    @Order(1)
    void exportReturnsPayerData() {
        auth().when().get("/api/v1/payers/" + payerId + "/export")
                .then().statusCode(200)
                .body("payer.name", equalTo("Fulano Titular"))
                .body("payer.document", equalTo("39053344705"))
                .body("charges.size()", greaterThanOrEqualTo(1))
                .body("payments.size()", greaterThanOrEqualTo(1))
                .body("exported_at", not(equalTo(null)));
    }

    @Test
    @Order(2)
    void anonymizeErasesPiiButKeepsFinancialFacts() {
        auth().when().post("/api/v1/payers/" + payerId + "/anonymize")
                .then().statusCode(200).body("anonymized", equalTo(true));

        // PII apagada; fatos financeiros preservados
        QuarkusTransaction.requiringNew().run(() -> {
            Payer p = Payer.findById(UUID.fromString(payerId));
            assertEquals("Titular removido", p.name);
            assertNull(p.document, "CPF apagado");
            assertNull(p.email, "e-mail apagado");
            org.junit.jupiter.api.Assertions.assertNotNull(p.deletedAt, "pagador anonimizado é removido");

            long payments = br.com.cobrazap.billingengine.Payment.count(
                    "chargeId = ?1", UUID.fromString(chargeId));
            assertEquals(1, payments, "pagamento (fato financeiro) preservado");
            long charges = br.com.cobrazap.billingengine.Charge.count("payerId = ?1", UUID.fromString(payerId));
            assertEquals(1, charges, "cobrança (fato financeiro) preservada");
        });
    }

    @Test
    @Order(3)
    void otherTenantCannotExportOrAnonymize() {
        // RN-061 (isolamento multi-tenant, doc 08 §7): outro tenant não alcança o pagador deste.
        String otherToken = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Outro", "name", "Estranho",
                        "email", "estranho@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register").then().statusCode(200).extract().path("access_token");
        var other = given().header("Authorization", "Bearer " + otherToken).contentType(ContentType.JSON);
        other.when().get("/api/v1/payers/" + payerId + "/export").then().statusCode(404);
        other.when().post("/api/v1/payers/" + payerId + "/anonymize").then().statusCode(404);
    }
}
