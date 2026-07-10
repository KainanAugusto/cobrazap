package br.com.cobrazap.catalog;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Assinatura de um plano por um pagador (RN-002). */
@Entity
@Table(name = "contract")
public class Contract extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "payer_id")
    public UUID payerId;

    @Column(name = "plan_id")
    public UUID planId;

    /** Valor efetivo — pode diferir do plano (desconto individual, RN-002). */
    public BigDecimal amount;

    @Column(name = "due_day")
    public short dueDay;

    @Column(name = "start_date")
    public LocalDate startDate;

    /** RN-002: auto = Pix Automático quando houver autorização ativa; manual = só régua. */
    @Column(name = "billing_mode")
    public String billingMode = "manual";

    public String status = "active";

    @Column(name = "paused_at")
    public Instant pausedAt;

    @Column(name = "canceled_at")
    public Instant canceledAt;

    @Column(name = "cancel_reason")
    public String cancelReason;

    @Column(name = "import_batch_id")
    public UUID importBatchId;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public static Contract findByTenant(UUID tenantId, UUID id) {
        return find("tenantId = ?1 and id = ?2", tenantId, id).firstResult();
    }

    public static List<Contract> listByTenant(UUID tenantId, String status) {
        if (status == null || status.isBlank()) {
            return list("tenantId = ?1 order by createdAt desc", tenantId);
        }
        return list("tenantId = ?1 and status = ?2 order by createdAt desc", tenantId, status);
    }
}
