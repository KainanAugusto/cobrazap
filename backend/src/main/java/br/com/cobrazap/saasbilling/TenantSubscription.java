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

    /** Plano Grátis (RN-054): 50 cobranças/mês, canal assistido, sem expiração. */
    public static TenantSubscription gratis(UUID tenantId) {
        var s = new TenantSubscription();
        s.id = UUID.randomUUID();
        s.tenantId = tenantId;
        s.plan = "gratis";
        s.monthlyPrice = BigDecimal.ZERO;
        s.chargeQuota = 50;
        s.msgFairUse = 8;
        s.overagePrice = BigDecimal.ZERO;
        return s;
    }
}
