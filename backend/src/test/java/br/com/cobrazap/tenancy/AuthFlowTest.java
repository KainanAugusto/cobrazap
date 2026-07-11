package br.com.cobrazap.tenancy;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.notNullValue;

/** Fluxo completo de auth (doc 06 §1): registro no trial de 14 dias → login → /me → refresh rotativo. */
@QuarkusTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AuthFlowTest {

    static final String EMAIL = "dono@academiateste.com.br";
    static final String PASSWORD = "senha-super-secreta";
    static String refreshToken;
    static String accessToken;

    @Test
    @Order(1)
    void registerStartsReverseTrial() {
        var response = given()
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "tenantName", "Academia Teste",
                        "segment", "academia",
                        "name", "Dono Teste",
                        "email", EMAIL,
                        "password", PASSWORD))
                .when().post("/api/v1/auth/register")
                .then().statusCode(200)
                .body("user.role", equalTo("owner"))                 // RN-060
                .body("tenant.send_channel", equalTo("assisted"))    // RN-037: assistido é o default universal
                .body("tenant.status", equalTo("trial"))             // RN-052: reverse trial de 14 dias
                .body("tenant.trial_ends_at", notNullValue())
                .body("tenant.trial_days_left", greaterThanOrEqualTo(13))
                .body("access_token", notNullValue())
                .body("refresh_token", notNullValue())
                .extract();
        accessToken = response.path("access_token");
        refreshToken = response.path("refresh_token");
    }

    @Test
    @Order(2)
    void duplicateEmailIsRejected() {
        given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Outra", "name", "Alguém", "email", EMAIL, "password", PASSWORD))
                .when().post("/api/v1/auth/register")
                .then().statusCode(409);
    }

    @Test
    @Order(3)
    void loginReturnsTokens() {
        accessToken = given().contentType(ContentType.JSON)
                .body(Map.of("email", EMAIL, "password", PASSWORD))
                .when().post("/api/v1/auth/login")
                .then().statusCode(200)
                .body("user.email", equalTo(EMAIL))
                .extract().path("access_token");
    }

    @Test
    @Order(4)
    void wrongPasswordIsGeneric401() {
        given().contentType(ContentType.JSON)
                .body(Map.of("email", EMAIL, "password", "senha-errada-123"))
                .when().post("/api/v1/auth/login")
                .then().statusCode(401);
    }

    @Test
    @Order(5)
    void meRequiresAuthAndReturnsTenant() {
        given().when().get("/api/v1/me").then().statusCode(401);

        given().header("Authorization", "Bearer " + accessToken)
                .when().get("/api/v1/me")
                .then().statusCode(200)
                .body("tenant.name", equalTo("Academia Teste"))
                .body("user.role", equalTo("owner"));
    }

    @Test
    @Order(6)
    void refreshRotatesAndBlocksReuse() {
        String newRefresh = given().contentType(ContentType.JSON)
                .body(Map.of("refreshToken", refreshToken))
                .when().post("/api/v1/auth/refresh")
                .then().statusCode(200)
                .body("access_token", notNullValue())
                .extract().path("refresh_token");

        // Reuso do token antigo (revogado na rotação) deve falhar
        given().contentType(ContentType.JSON)
                .body(Map.of("refreshToken", refreshToken))
                .when().post("/api/v1/auth/refresh")
                .then().statusCode(401);

        // O novo continua válido
        given().contentType(ContentType.JSON)
                .body(Map.of("refreshToken", newRefresh))
                .when().post("/api/v1/auth/refresh")
                .then().statusCode(200);
    }
}
