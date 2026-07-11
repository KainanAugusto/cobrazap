package br.com.cobrazap.messaging;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.Instant;
import java.util.UUID;

/**
 * Resposta do pagador na conversa de cobrança (RN-034/035). MVP não interpreta com IA:
 * entra na fila "respostas" para o atendente marcar pago/promessa/outro. Promessa silencia
 * a régua até a data prometida +1 (RN-035).
 */
@Entity
@Table(name = "payer_reply")
public class PayerReply extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "payer_id")
    public UUID payerId;

    @Column(name = "charge_id")
    public UUID chargeId;

    @Column(name = "message_log_id")
    public UUID messageLogId;

    public String body;

    public String status = "pending";

    @Column(name = "promise_date")
    public LocalDate promiseDate;

    @Column(name = "handled_by")
    public UUID handledBy;

    @Column(name = "handled_at")
    public Instant handledAt;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    /** RN-035: pagador com promessa em aberto (data prometida ainda não passou) silencia a régua. */
    public static boolean hasActivePromise(UUID tenantId, UUID payerId, LocalDate today) {
        return count("tenantId = ?1 and payerId = ?2 and status = 'handled_promise' "
                + "and promiseDate >= ?3", tenantId, payerId, today) > 0;
    }
}
