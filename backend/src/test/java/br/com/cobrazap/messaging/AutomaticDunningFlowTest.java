package br.com.cobrazap.messaging;

import br.com.cobrazap.billingengine.ChargeGenerationJob;
import br.com.cobrazap.dunning.DunningMaterializer;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fase 4 (E5): régua WhatsApp automática ponta a ponta + corrida pagamento×envio (RN-031).
 * Asserções no estado persistido (message_log/outbox/usage) — autoritativo e determinístico.
 * Instante de envio fixo (quarta 13:00 BRT) para a janela (RN-032) ser reproduzível.
 */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AutomaticDunningFlowTest {

    @Inject
    ChargeGenerationJob generationJob;

    @Inject
    DunningMaterializer materializer;

    @Inject
    MessageSenderJob senderJob;

    String token;
    UUID tenantId;
    String payerId;
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
    // Quarta-feira 13:00 BRT → dentro da janela (seg–sáb, 08:30–20:00), fora de feriado
    static final Instant OPEN = Instant.parse("2026-07-08T16:00:00Z");
    static final Instant SUNDAY = Instant.parse("2026-07-12T16:00:00Z");

    private io.restassured.specification.RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    /** Aproxima as tarefas agendadas do instante fixo de teste (materializer usa "hoje" real). */
    private void backdateScheduled() {
        QuarkusTransaction.requiringNew().run(() ->
                MessageOutbox.update("scheduledFor = ?1 where tenantId = ?2 and status = 'scheduled'",
                        OPEN.minusSeconds(3600), tenantId));
    }

    private long whatsappLogs() {
        return QuarkusTransaction.requiringNew().call(() -> MessageLog.count(
                "tenantId = ?1 and channel = 'whatsapp' and direction = 'outbound'", tenantId));
    }

    @Test
    @Order(0)
    void setupAutomaticTenant() {
        token = given().contentType(ContentType.JSON)
                .body(Map.of("tenantName", "Academia Auto", "name", "Owner",
                        "email", "auto@teste.com", "password", "senha-12345"))
                .when().post("/api/v1/auth/register")
                .then().statusCode(200).extract().path("access_token");
        tenantId = QuarkusTransaction.requiringNew().call(
                () -> br.com.cobrazap.tenancy.AppUser.findActiveByEmail("auto@teste.com").tenantId);

        // Chave Pix estática (sem PSP: o pixResolver cai no BR Code estático)
        auth().body(Map.of("pixStaticKey", "auto@teste.com.br"))
                .when().put("/api/v1/tenant/settings").then().statusCode(200);

        // Conecta a Cloud API (fake aceita token "sandbox…")
        auth().body(Map.of("phoneE164", "+5544990000000", "wabaId", "WABA1",
                        "phoneNumberId", "PNID1", "accessToken", "sandbox-meta-token"))
                .when().post("/api/v1/connections/whatsapp")
                .then().statusCode(200).body("connected", equalTo(true));

        // Liga o envio automático (RN-037/038)
        auth().body(Map.of("sendChannel", "automatic"))
                .when().put("/api/v1/tenant/settings")
                .then().statusCode(200).body("send_channel", equalTo("automatic"));

        String planId = auth().body(Map.of("name", "Plano Auto", "amount", "150.00"))
                .when().post("/api/v1/plans").then().statusCode(200).extract().path("id");
        payerId = auth().body(Map.of("name", "Ana Automática", "phone", "44 98888-0000"))
                .when().post("/api/v1/payers").then().statusCode(200).extract().path("id");
        auth().body(Map.of("payerId", payerId, "planId", planId,
                        "dueDay", Math.min(TODAY.getDayOfMonth(), 28),
                        "startDate", TODAY.minusMonths(1).toString()))
                .when().post("/api/v1/contracts").then().statusCode(200);
    }

    @Test
    @Order(1)
    void materializesAsScheduledForAutomatic() {
        generationJob.runAll();
        materializer.runAll();
        // Canal automático → tarefa nasce 'scheduled' (não 'awaiting_manual'): lista assistida vazia
        auth().when().get("/api/v1/send-tasks").then().statusCode(200).body("size()", equalTo(0));
        long scheduled = QuarkusTransaction.requiringNew().call(() ->
                MessageOutbox.count("tenantId = ?1 and status = 'scheduled'", tenantId));
        assertTrue(scheduled >= 1, "passo deveria nascer 'scheduled' no canal automático");
    }

    @Test
    @Order(2)
    void senderSendsViaCloudApiWithinWindow() {
        long before = whatsappLogs();
        backdateScheduled();

        senderJob.runAll(OPEN);

        // message_log outbound 'queued' com wa_message_id + custo; outbox vira 'sent'; usage conta a msg
        assertEquals(before + 1, whatsappLogs(), "deveria enviar 1 template automático");
        var log = QuarkusTransaction.requiringNew().call(() -> (MessageLog) MessageLog.find(
                "tenantId = ?1 and channel = 'whatsapp' and delivery = 'queued'", tenantId).firstResult());
        assertTrue(log != null && log.waMessageId != null, "envio registra wa_message_id (RN-036)");
        assertTrue(log.bodyPreview.contains("br.gov.bcb.pix"), "corpo carrega o Pix copia-e-cola");
        assertTrue(log.costEstimate != null && log.costEstimate.signum() > 0, "custo estimado (RN-051)");

        long sentTasks = QuarkusTransaction.requiringNew().call(() ->
                MessageOutbox.count("tenantId = ?1 and status = 'sent'", tenantId));
        assertTrue(sentTasks >= 1, "tarefa enviada some da fila 'scheduled'");
        Number msgs = QuarkusTransaction.requiringNew().call(() -> (Number) MessageLog.getEntityManager()
                .createNativeQuery("select coalesce(sum(msgs_sent),0) from usage_counter where tenant_id = :t")
                .setParameter("t", tenantId).getSingleResult());
        assertTrue(msgs.longValue() >= 1, "usage_counter conta a mensagem enviada (RN-051)");
    }

    @Test
    @Order(3)
    void paymentBeforeSendCancelsStep_RN031() {
        String chargeId = auth().body(Map.of("payerId", payerId, "amount", "80.00",
                        "dueDate", TODAY.toString(), "description", "Corrida"))
                .when().post("/api/v1/charges").then().statusCode(200).extract().path("id");
        materializer.runAll();

        // PAGA antes do envio → cancela todos os passos pendentes da cobrança (RN-031)
        auth().header("Idempotency-Key", "race-1").body(Map.of("method", "pix"))
                .when().post("/api/v1/charges/" + chargeId + "/settle-manual").then().statusCode(200);

        backdateScheduled();
        senderJob.runAll(OPEN);

        long sentForCharge = QuarkusTransaction.requiringNew().call(() -> MessageLog.count(
                "chargeId = ?1 and channel = 'whatsapp'", UUID.fromString(chargeId)));
        assertEquals(0, sentForCharge, "cobrança paga antes do envio não gera mensagem (RN-031)");
    }

    @Test
    @Order(4)
    void outsideWindowSlides_RN032() {
        auth().body(Map.of("payerId", payerId, "amount", "42.00",
                        "dueDate", TODAY.toString(), "description", "Domingo"))
                .when().post("/api/v1/charges").then().statusCode(200);
        materializer.runAll();
        backdateScheduled();
        long before = whatsappLogs();

        senderJob.runAll(SUNDAY); // domingo → janela fechada

        assertEquals(before, whatsappLogs(), "fora da janela (domingo) não envia — desliza (RN-032)");
        long stillScheduled = QuarkusTransaction.requiringNew().call(() ->
                MessageOutbox.count("tenantId = ?1 and status = 'scheduled'", tenantId));
        assertTrue(stillScheduled >= 1, "tarefa permanece 'scheduled' para a próxima abertura");
    }
}
