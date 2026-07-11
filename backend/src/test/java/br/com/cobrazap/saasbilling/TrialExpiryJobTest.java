package br.com.cobrazap.saasbilling;

import br.com.cobrazap.tenancy.AppUser;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** RN-052 → RN-054: o trial vencido sem assinatura cai para o piso Grátis, sem perder dados. */
@QuarkusTest
class TrialExpiryJobTest {

    @Inject
    TrialExpiryJob job;

    private UUID register(String email) {
        given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Trial " + email, "name", "Owner",
                        "email", email, "password", "senha-12345"))
                .when().post("/api/v1/auth/register")
                .then().statusCode(200);
        return QuarkusTransaction.requiringNew().call(
                () -> AppUser.findActiveByEmail(email).tenantId);
    }

    private static void backdateTrial(UUID tenantId, Instant when) {
        QuarkusTransaction.requiringNew().run(() -> {
            Tenant t = Tenant.findById(tenantId);
            t.trialEndsAt = when;
        });
    }

    private static String statusOf(UUID tenantId) {
        return QuarkusTransaction.requiringNew().call(() -> ((Tenant) Tenant.findById(tenantId)).status);
    }

    @Test
    void expiredTrialFallsToFreeFloor() {
        UUID tenantId = register("expira@trial.test");
        backdateTrial(tenantId, Instant.now().minus(1, ChronoUnit.DAYS));

        job.runAll();

        assertEquals("free", statusOf(tenantId), "trial vencido sem assinatura → piso Grátis (RN-054)");
    }

    @Test
    void trialStillWithinDeadlineIsUntouched() {
        UUID tenantId = register("noprazo@trial.test");
        backdateTrial(tenantId, Instant.now().plus(5, ChronoUnit.DAYS));

        job.runAll();

        assertEquals("trial", statusOf(tenantId), "dentro do prazo permanece em trial");
    }

    @Test
    void paidTenantIsNotDowngraded() {
        UUID tenantId = register("pagante@trial.test");
        backdateTrial(tenantId, Instant.now().minus(1, ChronoUnit.DAYS));
        // Simula assinatura paga ativa
        QuarkusTransaction.requiringNew().run(() -> {
            TenantSubscription sub = TenantSubscription.find("tenantId", tenantId).firstResult();
            sub.plan = "profissional";
        });

        job.runAll();

        assertEquals("active", statusOf(tenantId), "quem assinou durante o trial vira active, não free");
    }
}
