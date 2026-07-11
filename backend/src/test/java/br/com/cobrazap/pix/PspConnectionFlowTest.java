package br.com.cobrazap.pix;

import br.com.cobrazap.shared.CryptoService;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Fase 3 (fundação): cifra AES-GCM das credenciais + conexão PSP via SPI (doc 07/08). */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PspConnectionFlowTest {

    @Inject
    CryptoService crypto;

    String token;

    @Test
    @Order(0)
    void cryptoRoundTripAndUniqueIvs() {
        String secret = "client_secret_muito_secreto";
        byte[] a = crypto.encrypt(secret);
        byte[] b = crypto.encrypt(secret);
        assertNotEquals(java.util.Arrays.toString(a), java.util.Arrays.toString(b),
                "IV aleatório: mesmo plaintext nunca gera o mesmo blob");
        assertEquals(secret, crypto.decrypt(a));
        assertEquals(secret, crypto.decrypt(b));
    }

    @Test
    @Order(1)
    void connectAsaasStoresEncryptedAndValidatesViaProvider() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia PSP", "name", "Owner",
                        "email", "psp@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register")
                .then().statusCode(200).extract().path("access_token");

        // Asaas (padrão): só a API key (sem certificado) → status ok
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("provider", "asaas", "api_key", "sandbox-asaas-key",
                        "pix_key", "psp@teste.com"))
                .when().post("/api/v1/connections/psp")
                .then().statusCode(200)
                .body("connected", equalTo(true))
                .body("provider", equalTo("asaas"))
                .body("status", equalTo("ok"));

        // API key sem valor → 422 (validação por provider)
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("provider", "asaas", "pix_key", "psp@teste.com"))
                .when().post("/api/v1/connections/psp")
                .then().statusCode(422);
    }

    @Test
    @Order(2)
    void invalidApiKeyMarksErrorWithoutLeakingSecret() {
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("provider", "asaas", "api_key", "chave-errada-999",
                        "pix_key", "psp@teste.com"))
                .when().post("/api/v1/connections/psp")
                .then().statusCode(200)
                .body("connected", equalTo(false))
                .body("status", equalTo("error"));

        PspConnection conn = PspConnection.find("provider", "asaas").firstResult();
        String raw = new String(conn.credentialsEnc, java.nio.charset.StandardCharsets.ISO_8859_1);
        org.junit.jupiter.api.Assertions.assertFalse(raw.contains("chave-errada-999"),
                "credencial em claro no banco é inaceitável (doc 08 §3)");
        assertEquals(CryptoService.CURRENT_KEY_ID, conn.credKeyId);
    }

    @Test
    @Order(3)
    void efiRequiresClientCredentials() {
        // Efí (avançado): api_key não basta — exige client_id/secret
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("provider", "efi", "api_key", "x", "pix_key", "psp@teste.com"))
                .when().post("/api/v1/connections/psp")
                .then().statusCode(422);
    }

    @Test
    @Order(4)
    void unknownProviderIsRejected() {
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("provider", "banco-do-ze", "api_key", "a", "pix_key", "c"))
                .when().post("/api/v1/connections/psp")
                .then().statusCode(422);
    }
}
