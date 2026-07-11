package br.com.cobrazap.saasbilling;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Assinatura do tenant no CobraZap (RN-050/051/054). */
@Entity
@Table(name = "tenant_subscription")
public class TenantSubscription extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    public String plan;

    @Column(name = "monthly_price")
    public BigDecimal monthlyPrice;

    @Column(name = "charge_quota")
    public int chargeQuota;

    @Column(name = "msg_fair_use")
    public int msgFairUse;

    @Column(name = "overage_price")
    public BigDecimal overagePrice;

    @Column(name = "billing_day")
    public short billingDay = 5;

    @Column(name = "started_at")
    public Instant startedAt = Instant.now();

    @Column(name = "canceled_at")
    public Instant canceledAt;

    /**
     * Piso Grátis permanente (RN-054) — linha criada no cadastro (doc 05 §4).
     * Franquias zeradas: RN-050/051 valem só para pagos; os tetos do trial/piso
     * (50 no período / 10 pagadores + 50/mês) vivem em {@link PlanLimits}.
     */
    public static TenantSubscription gratis(UUID tenantId) {
        var s = new TenantSubscription();
        s.id = UUID.randomUUID();
        s.tenantId = tenantId;
        s.applyPlan(PlanCatalog.GRATIS);
        return s;
    }

    /** Aplica os parâmetros de um plano do catálogo (assinatura/mudança de plano — RN-050). */
    public void applyPlan(PlanCatalog p) {
        this.plan = p.plan;
        this.monthlyPrice = p.monthlyPrice;
        this.chargeQuota = p.chargeQuota;
        this.msgFairUse = p.msgFairUse;
        this.overagePrice = p.overagePrice;
    }
}
