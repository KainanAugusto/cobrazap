package br.com.cobrazap.catalog;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Plano de mensalidade (RN-001): valor base, periodicidade (MVP: mensal), multa/juros/pontualidade. */
@Entity
@Table(name = "plan")
public class Plan extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    public String name;

    public BigDecimal amount;

    public String periodicity = "monthly";

    /** Limite legal 2.00 (RN-012); null = default do tenant. */
    @Column(name = "fine_pct")
    public BigDecimal finePct;

    /** Limite legal 1.00 a.m. (RN-012). */
    @Column(name = "interest_pct_month")
    public BigDecimal interestPctMonth;

    /** RN-013: valor (R$) de desconto até D0. */
    @Column(name = "punctuality_discount")
    public BigDecimal punctualityDiscount;

    @Column(name = "is_active")
    public boolean isActive = true;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public static Plan findByTenant(UUID tenantId, UUID id) {
        return find("tenantId = ?1 and id = ?2", tenantId, id).firstResult();
    }

    public static List<Plan> listByTenant(UUID tenantId) {
        return list("tenantId = ?1 order by name", tenantId);
    }
}
