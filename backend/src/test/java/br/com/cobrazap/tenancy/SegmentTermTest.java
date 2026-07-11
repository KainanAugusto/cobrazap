package br.com.cobrazap.tenancy;

import br.com.cobrazap.billingengine.ChargeGenerationJob;
import br.com.cobrazap.dunning.DunningMaterializer;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

/**
 * Posicionamento horizontal (doc 01): o termo da cobrança acompanha o segmento. Um condomínio
 * vê "taxa" na mensagem, não "mensalidade" — mesmo núcleo, sem fork de template por vertical.
 */
@QuarkusTest
class SegmentTermTest {

    @Inject
    ChargeGenerationJob generationJob;

    @Inject
    DunningMaterializer materializer;

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    @Test
    void condominioSeesTaxaNotMensalidade() {
        String token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Condomínio Central", "segment", "condominio",
                        "name", "Síndico", "email", "sindico@cond.test", "password", "senha-12345"))
                .when().post("/api/v1/auth/register").then().statusCode(200).extract().path("access_token");

        var auth = given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
        auth.body(Map.of("pixStaticKey", "cond@central.com.br")).when().put("/api/v1/tenant/settings")
                .then().statusCode(200).body("billing_term", equalTo("taxa")); // derivado do segmento

        String planId = auth.body(Map.of("name", "Taxa condominial", "amount", "450.00"))
                .when().post("/api/v1/plans").then().statusCode(200).extract().path("id");
        String payerId = auth.body(Map.of("name", "Morador 101", "phone", "44 90000-0101"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id");
        auth.body(Map.of("payerId", payerId, "planId", planId,
                        "dueDay", Math.min(TODAY.getDayOfMonth(), 28),
                        "startDate", TODAY.minusMonths(1).toString()))
                .when().post("/api/v1/contracts").then().statusCode(200);

        generationJob.runAll();
        materializer.runAll();

        // A mensagem da lista do dia usa o termo do tenant ("taxa"), não "mensalidade"
        auth.when().get("/api/v1/send-tasks").then().statusCode(200)
                .body("[0].message_text", containsString("taxa"))
                .body("[0].message_text", not(containsString("mensalidade")));
    }
}
