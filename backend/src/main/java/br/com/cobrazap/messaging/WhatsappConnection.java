package br.com.cobrazap.messaging;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Conexão WhatsApp do tenant (doc 05, doc 07 §2): número + token DELE (ADR-1), token cifrado
 * (AES-256-GCM). Enquanto não conectada, o tenant opera no assistido (RN-037).
 */
@Entity
@Table(name = "whatsapp_connection")
public class WhatsappConnection extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    public String provider = "meta_cloud";

    @Column(name = "phone_e164")
    public String phoneE164;

    @Column(name = "waba_id")
    public String wabaId;

    @Column(name = "phone_number_id")
    public String phoneNumberId;

    @Column(name = "credentials_enc")
    public byte[] credentialsEnc;

    @Column(name = "cred_key_id")
    public String credKeyId;

    @Column(name = "quality_rating")
    public String qualityRating;

    public String status = "pending";

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public static WhatsappConnection of(UUID tenantId) {
        return find("tenantId", tenantId).firstResult();
    }

    public static WhatsappConnection connectedOf(UUID tenantId) {
        return find("tenantId = ?1 and status = 'connected'", tenantId).firstResult();
    }

    public boolean isConnected() {
        return "connected".equals(status);
    }
}
