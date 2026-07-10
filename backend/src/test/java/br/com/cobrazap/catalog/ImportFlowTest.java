package br.com.cobrazap.catalog;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;

/** US-2.2: importação CSV — validação linha a linha, simulação, confirmação e rollback 24h. */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ImportFlowTest {

    static final String CSV = """
            nome;whatsapp;valor;dia_vencimento;plano;email;inicio
            Maria Silva;(44) 98888-7777;119,90;10;Plano Fit;maria@x.com;01/07/2026
            Pedro Santos;44 97777-6666;R$ 89,90;5;;;
            Linha Quebrada;123;abc;40;;;
            Maria Duplicada;44988887777;99,90;10;;;
            """;

    String token;
    String importId;

    @Test
    @Order(0)
    void setup() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia Import", "name", "Owner",
                        "email", "import@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register")
                .then().statusCode(200).extract().path("access_token");
    }

    @Test
    @Order(1)
    void uploadValidatesLineByLine() {
        var response = given().header("Authorization", "Bearer " + token)
                .multiPart("file", "alunos.csv", CSV.getBytes(StandardCharsets.UTF_8), "text/csv")
                .when().post("/api/v1/payers/import")
                .then().statusCode(200)
                .body("status", equalTo("simulated"))
                .body("total_rows", equalTo(4))
                .body("valid_rows", equalTo(2))                        // 2 linhas boas
                .body("errors.size()", greaterThanOrEqualTo(3))        // fone/valor/dia inválidos + duplicada
                .body("simulation.payers_to_create", equalTo(2))
                .extract();
        importId = response.path("import_id");
    }

    @Test
    @Order(2)
    void confirmCreatesPayersAndContracts() {
        given().header("Authorization", "Bearer " + token)
                .when().post("/api/v1/imports/" + importId + "/confirm")
                .then().statusCode(200)
                .body("payers_created", equalTo(2))
                .body("contracts_created", equalTo(2));

        // Normalização E.164 aplicada e plano criado por nome / gerado por valor
        given().header("Authorization", "Bearer " + token)
                .when().get("/api/v1/payers?q=maria")
                .then().statusCode(200)
                .body("[0].phone_e164", equalTo("+5544988887777"));
        given().header("Authorization", "Bearer " + token)
                .when().get("/api/v1/plans")
                .then().statusCode(200)
                .body("size()", equalTo(2)); // "Plano Fit" + "Mensalidade R$ 89,90"

        // Confirmar 2x não duplica (estado do lote)
        given().header("Authorization", "Bearer " + token)
                .when().post("/api/v1/imports/" + importId + "/confirm")
                .then().statusCode(409);
    }

    @Test
    @Order(3)
    void rollbackUndoesTheBatch() {
        given().header("Authorization", "Bearer " + token)
                .when().post("/api/v1/imports/" + importId + "/rollback")
                .then().statusCode(200)
                .body("payers_removed", equalTo(2))
                .body("contracts_removed", equalTo(2));

        given().header("Authorization", "Bearer " + token)
                .when().get("/api/v1/payers")
                .then().statusCode(200).body("size()", equalTo(0));

        // Rollback 2x → 409
        given().header("Authorization", "Bearer " + token)
                .when().post("/api/v1/imports/" + importId + "/rollback")
                .then().statusCode(409);
    }
}
