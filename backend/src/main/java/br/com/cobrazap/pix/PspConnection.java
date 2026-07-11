package br.com.cobrazap.pix;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Conexão do tenant com o PSP (doc 05): credenciais SEMPRE cifradas (AES-256-GCM, doc 08 §3). */
@Entity
@Table(name = "psp_connection")
public class PspConnection extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    public String provider = "asaas";

    @Column(name = "credentials_enc")
    public byte[] credentialsEnc;

    @Column(name = "cred_key_id")
    public String credKeyId;

    @Column(name = "pix_key")
    public String pixKey;

    public String status = "pending";

    @Column(name = "last_check_at")
    public Instant lastCheckAt;

    @Column(name = "last_error")
    public String lastError;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public static PspConnection activeOf(UUID tenantId) {
        return find("tenantId = ?1 and status = 'ok'", tenantId).firstResult();
    }

    public static PspConnection of(UUID tenantId, String provider) {
        return find("tenantId = ?1 and provider = ?2", tenantId, provider).firstResult();
    }
}
