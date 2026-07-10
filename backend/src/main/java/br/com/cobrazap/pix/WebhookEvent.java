package br.com.cobrazap.pix;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Payload bruto de webhook, gravado ANTES de processar (doc 05 §3.4: replay seguro + prova). */
@Entity
@Table(name = "webhook_event")
public class WebhookEvent extends PanacheEntityBase {

    @Id
    public UUID id;

    public String provider;

    @Column(name = "external_id")
    public String externalId;

    @JdbcTypeCode(SqlTypes.JSON)
    public String payload;

    @Column(name = "signature_ok")
    public boolean signatureOk;

    public boolean processed;

    @Column(name = "processed_at")
    public Instant processedAt;

    public String error;

    @Column(name = "received_at")
    public Instant receivedAt = Instant.now();

    /** Dedupe por (provider, external_id) — RN-040. Retorna null se já existe. */
    public static WebhookEvent recordOnce(String provider, String externalId,
                                          String payload, boolean signatureOk) {
        if (externalId != null
                && count("provider = ?1 and externalId = ?2", provider, externalId) > 0) {
            return null;
        }
        WebhookEvent event = new WebhookEvent();
        event.id = UUID.randomUUID();
        event.provider = provider;
        event.externalId = externalId;
        event.payload = payload;
        event.signatureOk = signatureOk;
        event.persist();
        return event;
    }
}
