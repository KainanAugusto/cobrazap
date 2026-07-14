package br.com.cobrazap.shared;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.restassured.RestAssured.given;

/**
 * Rate limiting (doc 08 §4, OWASP — brute force): acima do limite por IP/minuto, /auth responde
 * 429 sem processar. Perfil próprio com limite baixo (a suíte normal usa limite alto).
 */
@QuarkusTest
@TestProfile(RateLimitFlowTest.LowLimitProfile.class)
class RateLimitFlowTest {

    public static class LowLimitProfile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("cobrazap.rate-limit.auth-per-minute", "5");
        }
    }

    @Test
    void bruteForceOnLoginIsThrottled() {
        // 15 tentativas em rajada: mesmo se a janela de 1 min virar no meio, uma das janelas
        // recebe >5 → o 429 é garantido. As primeiras passam pelo filtro (401 do login errado).
        int unauthorized = 0;
        int throttled = 0;
        String throttledBody = null;
        for (int i = 0; i < 15; i++) {
            var res = given().contentType(ContentType.JSON)
                    .body(Map.of("email", "atacante@x.com", "password", "errada-" + i))
                    .when().post("/api/v1/auth/login");
            if (res.statusCode() == 401) {
                unauthorized++;
            } else if (res.statusCode() == 429) {
                throttled++;
                throttledBody = res.body().asString();
            }
        }
        org.junit.jupiter.api.Assertions.assertTrue(unauthorized >= 1,
                "abaixo do limite o filtro deixa passar (login errado = 401)");
        org.junit.jupiter.api.Assertions.assertTrue(throttled >= 1,
                "acima do limite o filtro corta com 429 (brute force)");
        org.junit.jupiter.api.Assertions.assertTrue(
                throttledBody != null && throttledBody.contains("rate-limited"),
                "429 com corpo RFC 7807 (type rate-limited)");
    }
}
