package br.com.cobrazap.saasbilling;

import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

/**
 * Billing do SaaS (doc 06 §6, doc 10): consumo do mês vs. franquia (RN-050) e ativação/mudança de
 * plano (conversão trial/piso → pago, RN-052). O excedente é contabilizado mas NUNCA bloqueia a
 * emissão (RN-050).
 *
 * TODO(coleta-assinatura): cobrança financeira da assinatura (dogfooding, doc 10 §6) — gerar a
 *  fatura mensal do tenant no próprio motor (Pix Automático/QR + régua) quando o adapter pixauto
 *  real existir (TODO sandbox-asaas). Até lá, coleta manual (Pix combinado) e `subscribe` registra.
 * TODO(rn-053): inadimplência do tenant — job diário sobre a fatura da assinatura: D+7 aviso
 *  (EmailSender), D+15 `tenant.status='blocked'` (bloqueia NOVAS emissões; réguas seguem),
 *  D+30 'suspended'. Depende da fatura do TODO(coleta-assinatura) existir.
 */
@Path("/api/v1/billing")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class BillingResource {

    @Inject
    TenantContext ctx;

    @Inject
    PlanLimits limits;

    public record SubscribeRequest(@NotBlank String plan) {
    }

    /** GET /billing/usage — plano, consumo do mês, excedente e aviso de 80% (RN-050). */
    @GET
    @Path("/usage")
    public Map<String, Object> usage() {
        return usageOf(ctx.tenantId());
    }

    /** GET /billing/plans — catálogo de planos (fonte única {@link PlanCatalog}) para a tela de assinatura. */
    @GET
    @Path("/plans")
    public java.util.List<Map<String, Object>> plans() {
        return java.util.Arrays.stream(PlanCatalog.values())
                .filter(PlanCatalog::isPaid)
                .map(p -> Map.<String, Object>of(
                        "plan", p.plan,
                        "monthly_price", p.monthlyPrice.toPlainString(),
                        "charge_quota", p.chargeQuota,
                        "msg_fair_use", p.msgFairUse,
                        "overage_price", p.overagePrice.toPlainString()))
                .toList();
    }

    /**
     * POST /billing/subscribe — ativa/troca o plano. Pago → `status=active` + `first_paid_at`
     * (conversão, RN-052); `gratis` → downgrade para o piso (RN-054, se dentro dos limites).
     * A cobrança financeira em si é externa/manual no beta (ver doc 12).
     */
    @POST
    @Path("/subscribe")
    @RolesAllowed("owner")
    @Transactional
    public Map<String, Object> subscribe(SubscribeRequest req) {
        PlanCatalog target;
        try {
            target = PlanCatalog.of(req.plan());
        } catch (IllegalArgumentException e) {
            throw new ProblemException(422, "unknown-plan", "Plano inválido",
                    "Planos: gratis, essencial, profissional, business.");
        }
        Tenant tenant = Tenant.findById(ctx.tenantId());
        TenantSubscription sub = TenantSubscription.find("tenantId", ctx.tenantId()).firstResult();

        if (target.isPaid()) {
            sub.applyPlan(target);
            tenant.status = "active";
            if (tenant.firstPaidAt == null) {
                tenant.firstPaidAt = java.time.Instant.now(); // conversão trial/piso → pago (RN-052)
            }
            AuditLog.record(ctx.tenantId(), ctx.userId(), "billing.subscribe", "tenant_subscription", sub.id);
        } else {
            // Downgrade para o piso Grátis: permitido só se dentro do limite de pagadores (RN-054)
            if (Payer.countActive(ctx.tenantId()) > PlanLimits.FREE_MAX_ACTIVE_PAYERS) {
                throw new ProblemException(409, "downgrade-over-limit", "Acima do limite do piso",
                        "O piso Grátis permite até " + PlanLimits.FREE_MAX_ACTIVE_PAYERS
                                + " pagadores ativos. Reduza a base antes de fazer downgrade.");
            }
            sub.applyPlan(PlanCatalog.GRATIS);
            tenant.status = "free";
            tenant.sendChannel = "assisted"; // RN-054: piso é assistido
            AuditLog.record(ctx.tenantId(), ctx.userId(), "billing.downgrade", "tenant_subscription", sub.id);
        }
        return usageOf(ctx.tenantId());
    }

    private Map<String, Object> usageOf(java.util.UUID tenantId) {
        Tenant tenant = Tenant.findById(tenantId);
        TenantSubscription sub = TenantSubscription.find("tenantId", tenantId).firstResult();
        LocalDate today = LocalDate.now(ZoneId.of(tenant.timezone));
        long used = limits.monthUsage(tenantId, today);

        boolean paid = sub != null && !"gratis".equals(sub.plan);
        int quota = sub == null ? 0 : sub.chargeQuota;
        long overage = paid && quota > 0 ? Math.max(0, used - quota) : 0;
        BigDecimal overageCost = sub == null ? BigDecimal.ZERO
                : sub.overagePrice.multiply(BigDecimal.valueOf(overage)).setScale(2, RoundingMode.HALF_UP);
        boolean nearLimit = paid && quota > 0 && used >= Math.ceil(quota * 0.8);

        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("plan", sub == null ? "gratis" : sub.plan);
        json.put("status", tenant.status);
        json.put("monthly_price", sub == null ? "0.00" : sub.monthlyPrice.toPlainString());
        json.put("charge_quota", quota);          // 0 = sem franquia (piso/trial usam limites da RN-052/054)
        json.put("charges_used", used);
        json.put("overage", overage);
        json.put("overage_cost", overageCost.toPlainString());
        json.put("near_limit", nearLimit);        // RN-050: aviso a 80% da franquia
        json.put("trial_days_left", tenant.trialDaysLeft());
        json.put("first_paid_at", tenant.firstPaidAt);
        return json;
    }
}
