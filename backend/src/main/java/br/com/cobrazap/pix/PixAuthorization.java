package br.com.cobrazap.pix;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Autorização de Pix Automático de um contrato (RN-020..026, doc 05). Ciclo:
 * invited → pending → active (débito sozinho) | rejected/expired; active → revoked (RN-024).
 * `join_token` identifica a página pública de adesão de forma não-enumerável (RN-026).
 */
@Entity
@Table(name = "pix_authorization")
public class PixAuthorization extends PanacheEntityBase {

    private static final SecureRandom RANDOM = new SecureRandom();

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "payer_id")
    public UUID payerId;

    @Column(name = "contract_id")
    public UUID contractId;

    /** idRec/recorrência no PSP — preenchido quando o adapter real criar a recorrência. */
    @Column(name = "psp_rec_id")
    public String pspRecId;

    @Column(name = "join_token")
    public String joinToken;

    public BigDecimal amount;

    public String status = "invited";

    @Column(name = "invited_at")
    public Instant invitedAt = Instant.now();

    @Column(name = "activated_at")
    public Instant activatedAt;

    @Column(name = "revoked_at")
    public Instant revokedAt;

    @Column(name = "retry_enabled")
    public boolean retryEnabled = true;

    /** RN-026: token ≥128 bits, não-enumerável, URL-safe. */
    public static String newJoinToken() {
        byte[] bytes = new byte[24]; // 192 bits
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static PixAuthorization byJoinToken(String token) {
        return find("joinToken", token).firstResult();
    }

    /** Autorização "viva" (única por contrato — índice parcial do schema). */
    public static PixAuthorization aliveOf(UUID contractId) {
        return find("contractId = ?1 and status in ('invited','pending','active')", contractId)
                .firstResult();
    }
}
