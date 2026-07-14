package br.com.cobrazap.saasbilling;

import br.com.cobrazap.tenancy.AppUser;
import br.com.cobrazap.tenancy.Tenant;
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
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.notNullValue;

/** Billing do SaaS (doc 10, RN-050/052): assinatura (conversão), consumo/excedente, downgrade. */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class BillingFlowTest {

    String token;
    UUID tenantId;

    private io.restassured.specification.RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    @Test
    @Order(0)
    void setup() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia Bill", "name", "Owner",
                        "email", "bill@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register").then().statusCode(200).extract().path("access_token");
        tenantId = QuarkusTransaction.requiringNew().call(
                () -> AppUser.findActiveByEmail("bill@teste.com").tenantId);
    }

    @Test
    @Order(1)
    void plansCatalogListsPaidPlans() {
        auth().when().get("/api/v1/billing/plans")
                .then().statusCode(200)
                .body("size()", equalTo(3))
                .body("find { it.plan == 'essencial' }.monthly_price", equalTo("97.00"))
                .body("find { it.plan == 'business' }.charge_quota", equalTo(1200));
    }

    @Test
    @Order(1)
    void trialUsageStartsOnGratisLine() {
        auth().when().get("/api/v1/billing/usage")
                .then().statusCode(200)
                .body("plan", equalTo("gratis"))
                .body("status", equalTo("trial"))
                .body("trial_days_left", greaterThan(0));
    }

    @Test
    @Order(2)
    void subscribeConvertsToActiveAndSetsFirstPaid() {
        auth().body(Map.of("plan", "essencial"))
                .when().post("/api/v1/billing/subscribe")
                .then().statusCode(200)
                .body("plan", equalTo("essencial"))
                .body("status", equalTo("active"))
                .body("monthly_price", equalTo("97.00"))
                .body("charge_quota", equalTo(150))
                .body("first_paid_at", notNullValue());
    }

    @Test
    @Order(3)
    void overageIsCountedButNeverBlocks() {
        // Simula 152 cobranças emitidas no mês (2 acima da franquia de 150 do Essencial)
        QuarkusTransaction.requiringNew().run(() ->
                TenantSubscription.getEntityManager().createNativeQuery(
                                "insert into usage_counter (tenant_id, month, charges_issued) values (?1, ?2, 152) "
                                        + "on conflict (tenant_id, month) do update set charges_issued = 152")
                        .setParameter(1, tenantId)
                        .setParameter(2, LocalDate.now().withDayOfMonth(1))
                        .executeUpdate());

        auth().when().get("/api/v1/billing/usage")
                .then().statusCode(200)
                .body("charges_used", equalTo(152))
                .body("overage", equalTo(2))
                .body("overage_cost", equalTo("1.60"))   // 2 × R$0,80
                .body("near_limit", equalTo(true));

        // RN-050: mesmo acima da franquia, emitir NOVA cobrança nunca é bloqueado p/ plano pago
        String payerId = auth().body(Map.of("name", "Cliente", "phone", "44 90000-7777"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id");
        auth().body(Map.of("payerId", payerId, "amount", "10.00",
                        "dueDate", LocalDate.now().plusDays(2).toString(), "description", "Extra"))
                .when().post("/api/v1/charges").then().statusCode(200);
    }

    @Test
    @Order(4)
    void downgradeToGratisReturnsToFreeFloor() {
        auth().body(Map.of("plan", "gratis"))
                .when().post("/api/v1/billing/subscribe")
                .then().statusCode(200)
                .body("plan", equalTo("gratis"))
                .body("status", equalTo("free"));

        // canal volta a assistido (RN-054)
        String channel = QuarkusTransaction.requiringNew().call(
                () -> ((Tenant) Tenant.findById(tenantId)).sendChannel);
        org.junit.jupiter.api.Assertions.assertEquals("assisted", channel);
    }
}
