package br.com.cobrazap.pix;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Artefato emitido no PSP (doc 05): QR dinâmico (cob) na Fase 3; instrução (cobr) na Fase 5. */
@Entity
@Table(name = "pix_document")
public class PixDocument extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "charge_id")
    public UUID chargeId;

    @Column(name = "doc_type")
    public String docType = "cob";

    public String txid;

    public BigDecimal amount;

    @Column(name = "copy_paste")
    public String copyPaste;

    public String status = "active";

    @Column(name = "attempt_no")
    public short attemptNo = 1;

    @Column(name = "expires_at")
    public Instant expiresAt;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public static PixDocument activeOf(UUID chargeId) {
        return find("chargeId = ?1 and status = 'active' order by createdAt desc", chargeId).firstResult();
    }

    public static PixDocument byTxid(String txid) {
        return find("txid", txid).firstResult();
    }
}
