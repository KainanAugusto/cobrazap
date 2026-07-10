package br.com.cobrazap.billingengine;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Uma parcela concreta (RN-011/014). Total devido = base + adjustment + fine + interest. */
@Entity
@Table(name = "charge")
public class Charge extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "contract_id")
    public UUID contractId;          // null = avulsa (US-3.2)

    @Column(name = "payer_id")
    public UUID payerId;

    public String kind = "recurring";

    public LocalDate competence;     // 1º dia do mês (null p/ avulsa)

    @Column(name = "base_amount")
    public BigDecimal baseAmount;

    public BigDecimal adjustment = BigDecimal.ZERO;

    @Column(name = "fine_amount")
    public BigDecimal fineAmount = BigDecimal.ZERO;

    @Column(name = "interest_amount")
    public BigDecimal interestAmount = BigDecimal.ZERO;

    @Column(name = "paid_amount")
    public BigDecimal paidAmount = BigDecimal.ZERO;

    @Column(name = "due_date")
    public LocalDate dueDate;

    public String status = "scheduled"; // RN-014

    public String via;

    @Column(name = "paid_at")
    public Instant paidAt;

    public String description;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public BigDecimal totalDue() {
        return baseAmount.add(adjustment).add(fineAmount).add(interestAmount);
    }

    public boolean isOpen() {
        return status.equals("scheduled") || status.equals("issued") || status.equals("overdue");
    }

    public static Charge findByTenant(UUID tenantId, UUID id) {
        return find("tenantId = ?1 and id = ?2", tenantId, id).firstResult();
    }
}
