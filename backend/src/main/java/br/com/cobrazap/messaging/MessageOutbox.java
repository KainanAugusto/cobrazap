package br.com.cobrazap.messaging;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Outbox de mensagens (doc 04 §4). Canal assistido (RN-037): passos nascem
 * `awaiting_manual` e viram tarefas da lista do dia; `sent_manual` no clique (RN-038).
 */
@Entity
@Table(name = "message_outbox")
public class MessageOutbox extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "payer_id")
    public UUID payerId;

    @Column(name = "charge_id")
    public UUID chargeId;

    @Column(name = "template_key")
    public String templateKey;

    @Column(name = "scheduled_for")
    public Instant scheduledFor;

    public String status = "scheduled";

    @Column(name = "sent_at")
    public Instant sentAt;

    @Column(name = "fail_reason")
    public String failReason;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    /** RN-031 (variante assistida): pagamento cancela todos os passos pendentes da cobrança. */
    public static long cancelPendingOf(UUID chargeId) {
        return update("status = 'skipped_paid' where chargeId = ?1 "
                + "and status in ('scheduled','awaiting_manual')", chargeId);
    }
}
