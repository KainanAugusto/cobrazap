package br.com.cobrazap.reconciliation;

import br.com.cobrazap.billingengine.Charge;
import br.com.cobrazap.billingengine.ChargeEvent;
import br.com.cobrazap.billingengine.Payment;
import br.com.cobrazap.messaging.MessageOutbox;
import br.com.cobrazap.pix.PixDocument;
import br.com.cobrazap.tenancy.Tenant;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Fonte de verdade da liquidação (RN-040): aplica um Pix recebido de forma idempotente
 * por e2eid, baixa a cobrança, para a régua (RN-031) e agenda o recibo (RN-043).
 */
@ApplicationScoped
public class PaymentIngestService {

    private static final Logger LOG = Logger.getLogger(PaymentIngestService.class);

    public enum Source { WEBHOOK, RECONCILIATION }

    public record PixReceived(String e2eid, String txid, BigDecimal amount, Instant receivedAt,
                              String provider, Source source) {

        /** Recebido por webhook de um PSP (Asaas/Efí). */
        public static PixReceived fromWebhook(String provider, String e2eid, String txid,
                                              BigDecimal amount, Instant receivedAt) {
            return new PixReceived(e2eid, txid, amount, receivedAt, provider, Source.WEBHOOK);
        }

        /** Detectado pela reconciliação diária (RN-040) — sem e2eid. */
        public static PixReceived fromReconciliation(String provider, String txid, BigDecimal amount) {
            return new PixReceived(null, txid, amount, null, provider, Source.RECONCILIATION);
        }

        String actor() {
            return source == Source.RECONCILIATION ? "system:reconciliation" : "webhook:" + provider;
        }
    }

    /** @return true se aplicou; false se ignorado (duplicado/txid desconhecido). */
    @Transactional
    public boolean apply(PixReceived pix) {
        PixDocument doc = PixDocument.byTxid(pix.txid());
        if (doc == null) {
            LOG.warnf("webhook pix com txid desconhecido: %s (vai à reconciliação)", pix.txid());
            return false;
        }
        // Idempotência por e2eid (chave única parcial no banco é o backstop)
        if (pix.e2eid() != null && Payment.count("tenantId = ?1 and e2eid = ?2",
                doc.tenantId, pix.e2eid()) > 0) {
            LOG.infof("pagamento duplicado ignorado (e2eid=%s)", pix.e2eid());
            return false;
        }
        Charge charge = Charge.findById(doc.chargeId);
        if (charge == null || !charge.isOpen()) {
            LOG.warnf("pagamento para cobrança não-aberta %s (status=%s) — fila atenção futura",
                    doc.chargeId, charge == null ? "?" : charge.status);
            return false;
        }

        Payment payment = new Payment();
        payment.id = UUID.randomUUID();
        payment.tenantId = charge.tenantId;
        payment.chargeId = charge.id;
        payment.amount = pix.amount();
        payment.method = "pix";
        payment.receivedAt = pix.receivedAt() != null ? pix.receivedAt() : Instant.now();
        payment.e2eid = pix.e2eid();
        payment.persist();

        doc.status = "settled";

        Tenant tenant = Tenant.findById(charge.tenantId);
        LocalDate today = LocalDate.now(ZoneId.of(tenant.timezone));
        charge.paidAmount = charge.paidAmount.add(pix.amount());
        charge.paidAt = payment.receivedAt;
        charge.via = "pix_qr";
        charge.status = today.isAfter(charge.dueDate) ? "paid_late" : "paid";
        String eventName = pix.source() == Source.RECONCILIATION
                ? "payment_received:reconciliation" : "payment_received:webhook";
        ChargeEvent.record(charge, eventName, pix.actor());

        long canceled = MessageOutbox.cancelPendingOf(charge.id); // RN-031
        enqueueReceipt(tenant, charge);                            // RN-043
        LOG.infof("cobrança %s paga via webhook (%d passos cancelados)", charge.id, canceled);
        return true;
    }

    /** Recibo entra na outbox: tarefa assistida (canal Grátis) ou envio automático (Fase 4). */
    private void enqueueReceipt(Tenant tenant, Charge charge) {
        MessageOutbox receipt = new MessageOutbox();
        receipt.id = UUID.randomUUID();
        receipt.tenantId = charge.tenantId;
        receipt.payerId = charge.payerId;
        receipt.chargeId = charge.id;
        receipt.templateKey = "receipt";
        receipt.scheduledFor = Instant.now();
        receipt.status = "assisted".equals(tenant.sendChannel) ? "awaiting_manual" : "scheduled";
        receipt.persist();
    }

}
