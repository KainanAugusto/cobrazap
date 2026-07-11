package br.com.cobrazap.saasbilling;

import java.math.BigDecimal;

/**
 * Catálogo de planos do SaaS (doc 10 §2). `gratis` é o piso permanente (sem franquia de
 * cobranças — RN-054); os pagos têm franquia mensal + excedente por cobrança (RN-050, nunca
 * bloqueia a emissão). Fonte única dos parâmetros de assinatura.
 */
public enum PlanCatalog {
    GRATIS("gratis", "0.00", 0, 0, "0.0000"),
    ESSENCIAL("essencial", "97.00", 150, 8, "0.8000"),
    PROFISSIONAL("profissional", "197.00", 400, 8, "0.7000"),
    BUSINESS("business", "397.00", 1200, 8, "0.6000");

    public final String plan;
    public final BigDecimal monthlyPrice;
    public final int chargeQuota;   // cobranças emitidas/mês inclusas (RN-050)
    public final int msgFairUse;    // msgs por cobrança inclusas (RN-051)
    public final BigDecimal overagePrice; // R$ por cobrança excedente (RN-050)

    PlanCatalog(String plan, String price, int quota, int fairUse, String overage) {
        this.plan = plan;
        this.monthlyPrice = new BigDecimal(price);
        this.chargeQuota = quota;
        this.msgFairUse = fairUse;
        this.overagePrice = new BigDecimal(overage);
    }

    public boolean isPaid() {
        return this != GRATIS;
    }

    public static PlanCatalog of(String plan) {
        for (PlanCatalog p : values()) {
            if (p.plan.equals(plan)) {
                return p;
            }
        }
        throw new IllegalArgumentException("plano desconhecido: " + plan);
    }
}
