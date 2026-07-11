package br.com.cobrazap.messaging;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Espelho do que saiu (RN-036/038). Canal assistido: channel='wa_link', delivery='manual'. */
@Entity
@Table(name = "message_log")
public class MessageLog extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "payer_id")
    public UUID payerId;

    @Column(name = "charge_id")
    public UUID chargeId;

    public String direction = "outbound";

    public String channel = "wa_link";

    @Column(name = "wa_message_id")
    public String waMessageId;

    @Column(name = "template_key")
    public String templateKey;

    @Column(name = "body_preview")
    public String bodyPreview;

    public String delivery = "manual";

    @Column(name = "cost_estimate")
    public java.math.BigDecimal costEstimate;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public static MessageLog byWaMessageId(java.util.UUID tenantId, String waMessageId) {
        return find("tenantId = ?1 and waMessageId = ?2", tenantId, waMessageId).firstResult();
    }
}
