package br.com.cobrazap.catalog;

import br.com.cobrazap.saasbilling.PlanLimits;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

/**
 * Fase 1 (E2): pagadores/planos/contratos — RN-001..006,
 * isolamento multi-tenant (RN-061) e papéis (RN-060).
 */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CatalogFlowTest {

    String tokenA;
    String tokenB;
    String payerId;
    String planId;
    String contractId;

    static String register(String tenant, String email) {
        return given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", tenant, "name", "Owner", "email", email, "password", "senha-12345"))
                .when().post("/api/v1/auth/register")
                .then().statusCode(200).extract().path("access_token");
    }

    @Test
    @Order(0)
    void setupTenants() {
        tokenA = register("Academia A", "a@catalogo.test");
        tokenB = register("Academia B", "b@catalogo.test");
    }

    @Test
    @Order(1)
    void createPlanValidatesLegalLimits() {
        // RN-012: multa > 2% é rejeitada
        given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("name", "Plano Ilegal", "amount", "99.90", "finePct", "5.00"))
                .when().post("/api/v1/plans")
                .then().statusCode(400);

        planId = given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("name", "Plano Fit", "amount", "119.90",
                        "finePct", "2.00", "interestPctMonth", "1.00"))
                .when().post("/api/v1/plans")
                .then().statusCode(200)
                .body("name", equalTo("Plano Fit"))
                .extract().path("id");
    }

    @Test
    @Order(2)
    void createPayerNormalizesPhoneAndBlocksDuplicate() {
        payerId = given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("name", "João Souza", "phone", "(44) 99999-8888"))
                .when().post("/api/v1/payers")
                .then().statusCode(200)
                .body("phone_e164", equalTo("+5544999998888")) // US-2.1: normalização E.164
                .extract().path("id");

        // Duplicado por telefone → 409 (US-2.1)
        given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("name", "João Duplicado", "phone", "44999998888"))
                .when().post("/api/v1/payers")
                .then().statusCode(409);

        // Telefone inválido → 422
        given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("name", "Sem Fone", "phone", "123"))
                .when().post("/api/v1/payers")
                .then().statusCode(422);
    }

    @Test
    @Order(3)
    void tenantIsolationIsEnforced() {
        // RN-061: tenant B não vê nem altera dados do tenant A
        given().header("Authorization", "Bearer " + tokenB)
                .when().get("/api/v1/payers")
                .then().statusCode(200).body("size()", equalTo(0));

        given().header("Authorization", "Bearer " + tokenB).contentType(ContentType.JSON)
                .body(Map.of("name", "Invasor", "phone", "44988887777"))
                .when().put("/api/v1/payers/" + payerId)
                .then().statusCode(404);
    }

    @Test
    @Order(4)
    void contractLifecycleFollowsRules() {
        // RN-002: valor efetivo do contrato pode sobrescrever o plano
        contractId = given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("payerId", payerId, "planId", planId, "amount", "99.90", "dueDay", 10))
                .when().post("/api/v1/contracts")
                .then().statusCode(200)
                .body("amount", equalTo(99.90f))
                .body("billing_mode", equalTo("manual"))
                .body("status", equalTo("active"))
                .extract().path("id");

        // dueDay fora de 1–28 (RN-002) → 400
        given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("payerId", payerId, "planId", planId, "dueDay", 31))
                .when().post("/api/v1/contracts")
                .then().statusCode(400);

        // RN-004: pausa e retomada
        given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .when().post("/api/v1/contracts/" + contractId + "/pause")
                .then().statusCode(200).body("status", equalTo("paused"));
        given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .when().post("/api/v1/contracts/" + contractId + "/resume")
                .then().statusCode(200).body("status", equalTo("active"));

        // RN-006: reajuste
        given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("newAmount", "109.90"))
                .when().post("/api/v1/contracts/" + contractId + "/change-amount")
                .then().statusCode(200).body("amount", equalTo(109.90f));

        // Pagador com contrato ativo não pode ser removido
        given().header("Authorization", "Bearer " + tokenA)
                .when().delete("/api/v1/payers/" + payerId)
                .then().statusCode(409);

        // RN-005: cancelamento com motivo
        given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("reason", "Mudou de cidade"))
                .when().post("/api/v1/contracts/" + contractId + "/cancel")
                .then().statusCode(200)
                .body("status", equalTo("canceled"))
                .body("cancel_reason", equalTo("Mudou de cidade"));
    }

    @Test
    @Order(5)
    void freeFloorLimitsPayerCreation() {
        // RN-054: o teto de 10 pagadores só vale no piso 'free' (pós-trial). No trial (default do
        // cadastro) tudo é liberado — força o tenant A para o piso antes de exercer o limite.
        forceFreeFloor("a@catalogo.test");

        // Quantos pagadores ativos A já tem (testes anteriores criaram alguns)
        int existing = given().header("Authorization", "Bearer " + tokenA)
                .when().get("/api/v1/payers")
                .then().statusCode(200).extract().path("size()");

        for (int i = existing; i < PlanLimits.FREE_MAX_ACTIVE_PAYERS; i++) {
            given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                    .body(Map.of("name", "Aluno " + i, "phone", "4499999" + String.format("%04d", i)))
                    .when().post("/api/v1/payers")
                    .then().statusCode(200);
        }
        // No 11º ativo → 402 free-plan-limit (nunca apaga/afeta os existentes)
        given().header("Authorization", "Bearer " + tokenA).contentType(ContentType.JSON)
                .body(Map.of("name", "Aluno extra", "phone", "44999990099"))
                .when().post("/api/v1/payers")
                .then().statusCode(402)
                .body("type", org.hamcrest.Matchers.containsString("free-plan-limit"));
    }

    /** Expira o trial na marra (sem esperar o job) para exercer as regras do piso. */
    static void forceFreeFloor(String ownerEmail) {
        io.quarkus.narayana.jta.QuarkusTransaction.requiringNew().run(() -> {
            var owner = br.com.cobrazap.tenancy.AppUser.findActiveByEmail(ownerEmail);
            br.com.cobrazap.tenancy.Tenant tenant =
                    br.com.cobrazap.tenancy.Tenant.findById(owner.tenantId);
            tenant.status = "free";
        });
    }
}
