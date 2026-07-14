package br.com.cobrazap.pix;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.startsWith;

/**
 * Fase 5 (esqueleto): funil de adesões ao Pix Automático (RN-020/025/026) sobre o fake da SPI.
 * O adapter HTTP real é TODO(sandbox-asaas) — aqui valida-se o DOMÍNIO: convite, token
 * não-enumerável, página pública, limite de reenvio e cancelamento.
 */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PixAuthorizationFlowTest {

    String token;
    String contractId;
    String authorizationId;
    String joinToken;
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    private io.restassured.specification.RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    @Test
    @Order(0)
    void setupTenantWithPspAndContract() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia PixAuto", "name", "Owner",
                        "email", "pixauto@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register").then().statusCode(200).extract().path("access_token");
        auth().body(Map.of("provider", "asaas", "api_key", "sandbox-asaas-key",
                        "pix_key", "pixauto@teste.com"))
                .when().post("/api/v1/connections/psp")
                .then().statusCode(200).body("connected", equalTo(true));
        String planId = auth().body(Map.of("name", "Plano Auto", "amount", "120.00"))
                .when().post("/api/v1/plans").then().statusCode(200).extract().path("id");
        String payerId = auth().body(Map.of("name", "Paulo Adesão", "phone", "44 94444-0000"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id");
        contractId = auth().body(Map.of("payerId", payerId, "planId", planId,
                        "dueDay", Math.min(TODAY.getDayOfMonth(), 28),
                        "startDate", TODAY.toString()))
                .when().post("/api/v1/contracts").then().statusCode(200).extract().path("id");
    }

    @Test
    @Order(1)
    void inviteCreatesRecurrenceAndJoinLink() {
        var body = auth().body(Map.of("contractIds", List.of(contractId)))
                .when().post("/api/v1/pix-authorizations/invite")
                .then().statusCode(200)
                .body("invited.size()", equalTo(1))
                .body("errors.size()", equalTo(0))
                .body("invited[0].status", equalTo("pending"))     // fake criou a recorrência
                .body("invited[0].join_url", containsString("/join/"))
                .body("invited[0].wa_link", startsWith("https://wa.me/5544944440000?text="))
                .extract();
        authorizationId = body.path("invited[0].authorization_id");
        String joinUrl = body.path("invited[0].join_url");
        joinToken = joinUrl.substring(joinUrl.lastIndexOf('/') + 1);
        org.junit.jupiter.api.Assertions.assertTrue(joinToken.length() >= 32,
                "token ≥128 bits url-safe (RN-026)");

        // 2º convite p/ o mesmo contrato → 409 (autorização viva única)
        auth().body(Map.of("contractIds", List.of(contractId)))
                .when().post("/api/v1/pix-authorizations/invite")
                .then().statusCode(200)
                .body("errors[0].error", equalTo("authorization-exists"));
    }

    @Test
    @Order(2)
    void publicJoinPageShowsMinimalData() {
        given().when().get("/join/" + joinToken)
                .then().statusCode(200)
                .body("business", equalTo("Academia PixAuto"))
                .body("payer_first_name", equalTo("Paulo"))
                .body("amount", equalTo("120.00"))
                .body("status", notNullValue());
        given().when().get("/join/token-inexistente").then().statusCode(404);
    }

    @Test
    @Order(3)
    void resendRespectsMonthlyLimit_RN020() {
        // Original (1º convite) + 1 reenvio = 2/mês (limite RN-020); o 2º reenvio bloqueia
        auth().when().post("/api/v1/pix-authorizations/" + authorizationId + "/resend-invite")
                .then().statusCode(200);
        auth().when().post("/api/v1/pix-authorizations/" + authorizationId + "/resend-invite")
                .then().statusCode(429)
                .body("type", containsString("invite-limit"));
    }

    @Test
    @Order(4)
    void funnelListsAndCancelRevokes() {
        auth().when().get("/api/v1/pix-authorizations?status=pending")
                .then().statusCode(200).body("size()", equalTo(1));

        auth().when().post("/api/v1/pix-authorizations/" + authorizationId + "/cancel")
                .then().statusCode(200).body("status", equalTo("revoked"));

        auth().when().get("/api/v1/pix-authorizations?status=revoked")
                .then().statusCode(200).body("size()", equalTo(1));
    }
}
