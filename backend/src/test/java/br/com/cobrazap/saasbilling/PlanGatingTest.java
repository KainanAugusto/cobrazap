package br.com.cobrazap.saasbilling;

import br.com.cobrazap.tenancy.AppUser;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

/** Gating por status (RN-050/052/054): cap de emissão do trial e bloqueios do piso Grátis. */
@QuarkusTest
class PlanGatingTest {

    private String register(String email) {
        return given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Gating " + email, "name", "Owner",
                        "email", email, "password", "senha-12345"))
                .when().post("/api/v1/auth/register")
                .then().statusCode(200).extract().path("access_token");
    }

    private static UUID tenantOf(String email) {
        return QuarkusTransaction.requiringNew().call(() -> AppUser.findActiveByEmail(email).tenantId);
    }

    private static void forceStatus(UUID tenantId, String status) {
        QuarkusTransaction.requiringNew().run(() -> {
            Tenant t = Tenant.findById(tenantId);
            t.status = status;
        });
    }

    /** Semeia N cobranças reais no período do trial (o cap conta linhas de `charge`, não usage_counter). */
    private static void seedTrialCharges(UUID tenantId, UUID payerId, int count) {
        QuarkusTransaction.requiringNew().run(() ->
                TenantSubscription.getEntityManager().createNativeQuery(
                                "insert into charge (tenant_id, payer_id, kind, base_amount, due_date) "
                                        + "select ?1, ?2, 'oneoff', 10.00, current_date "
                                        + "from generate_series(1, ?3)")
                        .setParameter(1, tenantId)
                        .setParameter(2, payerId)
                        .setParameter(3, count)
                        .executeUpdate());
    }

    @Test
    void trialBlocksEmissionAfter50Charges() {
        String token = register("trialcap@gating.test");
        UUID tenantId = tenantOf("trialcap@gating.test");

        String payerId = given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("name", "Pagador", "phone", "44 90000-0001"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id");
        seedTrialCharges(tenantId, UUID.fromString(payerId), PlanLimits.TRIAL_MAX_CHARGES); // 50 no período

        // 51ª emissão no trial → 402 quota-exceeded (RN-052; nunca apaga as 50 já emitidas)
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("payerId", payerId, "amount", "50.00",
                        "dueDate", LocalDate.now().plusDays(3).toString(), "description", "Extra"))
                .when().post("/api/v1/charges")
                .then().statusCode(402)
                .body("type", containsString("quota-exceeded"));
    }

    @Test
    void trialCapIgnoresChargesBeforeTrialWindow() {
        // Cenário do tenant migrado pela V3: emissões ANTIGAS (fora da janela do trial) não contam.
        String token = register("migrado@gating.test");
        UUID tenantId = tenantOf("migrado@gating.test");
        String payerId = given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("name", "Antigo", "phone", "44 90000-0003"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id");

        // 60 cobranças criadas há 30 dias (antes do início do trial = trial_ends_at − 14d ≈ agora)
        QuarkusTransaction.requiringNew().run(() ->
                TenantSubscription.getEntityManager().createNativeQuery(
                                "insert into charge (tenant_id, payer_id, kind, base_amount, due_date, created_at) "
                                        + "select ?1, ?2, 'oneoff', 10.00, current_date, now() - interval '30 days' "
                                        + "from generate_series(1, 60)")
                        .setParameter(1, tenantId)
                        .setParameter(2, UUID.fromString(payerId))
                        .executeUpdate());

        // Trial segue com tudo liberado: a 1ª emissão NOVA passa (as 60 antigas não contam)
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("payerId", payerId, "amount", "50.00",
                        "dueDate", LocalDate.now().plusDays(3).toString(), "description", "Nova"))
                .when().post("/api/v1/charges")
                .then().statusCode(200);
    }

    @Test
    void freeFloorBlocksConnectingPsp() {
        String token = register("floorpsp@gating.test");
        forceStatus(tenantOf("floorpsp@gating.test"), "free");

        // RN-054: piso opera só com Pix estático local — conectar PSP exige assinar
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("provider", "asaas", "api_key", "sandbox-asaas-key",
                        "pix_key", "loja@teste.com"))
                .when().post("/api/v1/connections/psp")
                .then().statusCode(402)
                .body("type", containsString("trial-expired"));
    }

    @Test
    void freeFloorBlocksMonthlyDashboardButNotCsvExport() {
        String token = register("floorreport@gating.test");
        forceStatus(tenantOf("floorreport@gating.test"), "free");

        // doc 10 §2: piso tem só o painel "hoje" — visão mensal é recurso de trial/pago
        given().header("Authorization", "Bearer " + token)
                .when().get("/api/v1/dashboard/monthly")
                .then().statusCode(402)
                .body("type", containsString("trial-expired"));
        // …mas exportação NUNCA é bloqueada (portabilidade RN-053/LGPD)
        given().header("Authorization", "Bearer " + token)
                .when().get("/api/v1/reports/charges.csv")
                .then().statusCode(200);
        // e o painel "hoje" segue disponível
        given().header("Authorization", "Bearer " + token)
                .when().get("/api/v1/dashboard/today")
                .then().statusCode(200);
    }

    @Test
    void freeFloorKeepsReadingOperationAvailable() {
        String token = register("floorop@gating.test");
        // cria um pagador ainda no trial (operação legada)
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("name", "Legado", "phone", "44 90000-0002"))
                .when().post("/api/v1/payers").then().statusCode(200);

        forceStatus(tenantOf("floorop@gating.test"), "free");

        // RN-054: piso nunca trava leitura/operação existente
        given().header("Authorization", "Bearer " + token)
                .when().get("/api/v1/payers").then().statusCode(200);
        given().header("Authorization", "Bearer " + token)
                .when().get("/api/v1/charges").then().statusCode(200);
    }
}
