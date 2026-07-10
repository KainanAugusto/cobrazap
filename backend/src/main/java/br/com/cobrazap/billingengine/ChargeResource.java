package br.com.cobrazap.billingengine;

import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.catalog.Plan;
import br.com.cobrazap.catalog.Contract;
import br.com.cobrazap.messaging.MessageOutbox;
import br.com.cobrazap.saasbilling.PlanLimits;
import br.com.cobrazap.saasbilling.TenantSubscription;
import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Cobranças (doc 06 §3): lista/detalhe com memória de cálculo, avulsa, baixa manual, cancelar/write-off. */
@Path("/api/v1/charges")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ChargeResource {

    private static final Set<String> SETTLE_METHODS = Set.of("pix", "cash", "card", "other");

    @Inject
    TenantContext ctx;

    @Inject
    PlanLimits limits;

    @Inject
    ChargePricing pricing;

    public record OneOffRequest(@NotNull UUID payerId,
                                @NotNull @DecimalMin("0.01") BigDecimal amount,
                                @NotNull LocalDate dueDate,
                                @NotBlank String description) {
    }

    public record SettleRequest(@NotBlank String method, BigDecimal amount, String note) {
    }

    public record ReasonRequest(@NotBlank String reason) {
    }

    @GET
    public List<Map<String, Object>> list(@QueryParam("status") String status,
                                          @QueryParam("due_from") LocalDate dueFrom,
                                          @QueryParam("due_to") LocalDate dueTo,
                                          @QueryParam("page") @jakarta.ws.rs.DefaultValue("0") int page,
                                          @QueryParam("limit") @jakarta.ws.rs.DefaultValue("50") int limit) {
        StringBuilder query = new StringBuilder("tenantId = ?1");
        var params = new java.util.ArrayList<Object>(List.of(ctx.tenantId()));
        if (status != null && !status.isBlank()) {
            params.add(status);
            query.append(" and status = ?").append(params.size());
        }
        if (dueFrom != null) {
            params.add(dueFrom);
            query.append(" and dueDate >= ?").append(params.size());
        }
        if (dueTo != null) {
            params.add(dueTo);
            query.append(" and dueDate <= ?").append(params.size());
        }
        return Charge.<Charge>find(query.toString(), Sort.by("dueDate"), params.toArray())
                .page(Page.of(page, Math.min(limit, 200))).list()
                .stream().map(this::toJson).toList();
    }

    @GET
    @Path("/{id}")
    public Map<String, Object> detail(@PathParam("id") UUID id) {
        Charge charge = required(id);
        Map<String, Object> json = toJson(charge);
        json.put("timeline", ChargeEvent.<ChargeEvent>list("chargeId = ?1 order by createdAt", id)
                .stream().map(e -> Map.of("event", e.event, "actor", e.actor, "at", e.createdAt)).toList());
        return json;
    }

    /** Cobrança avulsa (US-3.2), ex.: taxa de matrícula. */
    @POST
    @Transactional
    public Map<String, Object> createOneOff(@Valid OneOffRequest req) {
        Payer payer = Payer.findActive(ctx.tenantId(), req.payerId());
        if (payer == null) {
            throw new ProblemException(404, "payer-not-found", "Pagador não encontrado", "");
        }
        // RN-054: avulsa também conta na franquia do Grátis
        TenantSubscription sub = limits.subscriptionOf(ctx.tenantId());
        if (sub != null && "gratis".equals(sub.plan)) {
            LocalDate month = LocalDate.now().withDayOfMonth(1);
            Number used = (Number) Charge.getEntityManager()
                    .createNativeQuery("select coalesce(charges_issued,0) from usage_counter "
                            + "where tenant_id = :t and month = :m")
                    .setParameter("t", ctx.tenantId()).setParameter("m", month)
                    .getResultStream().findFirst().orElse(0);
            if (used.longValue() >= PlanLimits.FREE_MAX_CHARGES_PER_MONTH) {
                throw new ProblemException(402, "free-plan-limit", "Limite do plano Grátis",
                        "O plano Grátis emite até " + PlanLimits.FREE_MAX_CHARGES_PER_MONTH
                                + " cobranças/mês.");
            }
        }

        Charge charge = new Charge();
        charge.id = UUID.randomUUID();
        charge.tenantId = ctx.tenantId();
        charge.payerId = payer.id;
        charge.kind = "oneoff";
        charge.baseAmount = req.amount();
        charge.dueDate = req.dueDate();
        charge.description = req.description();
        charge.persist();
        ChargeEvent.record(charge, "created", "user:" + ctx.userId());
        Charge.getEntityManager()
                .createNativeQuery("insert into usage_counter (tenant_id, month, charges_issued) "
                        + "values (:t, :m, 1) on conflict (tenant_id, month) do update "
                        + "set charges_issued = usage_counter.charges_issued + 1")
                .setParameter("t", ctx.tenantId())
                .setParameter("m", LocalDate.now().withDayOfMonth(1))
                .executeUpdate();
        return toJson(charge);
    }

    /** RN-015: baixa manual — para a régua (RN-031) e registra pagamento auditado. */
    @POST
    @Path("/{id}/settle-manual")
    @Transactional
    public Map<String, Object> settleManual(@PathParam("id") UUID id,
                                            @HeaderParam("Idempotency-Key") String idempotencyKey,
                                            @Valid SettleRequest req) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ProblemException(422, "idempotency-key-required", "Idempotency-Key obrigatório",
                    "Baixa manual exige o header Idempotency-Key (doc 06).");
        }
        if (!SETTLE_METHODS.contains(req.method())) {
            throw new ProblemException(422, "invalid-method", "Meio de pagamento inválido",
                    "Use: pix, cash, card ou other.");
        }
        Charge charge = required(id);
        if (!charge.isOpen()) {
            throw ProblemException.conflict("charge-not-payable", "Cobrança não está em aberto",
                    "Estado atual: " + charge.status + " (RN-014).");
        }

        LocalDate today = LocalDate.now(zoneOf(charge.tenantId));
        BigDecimal amount = req.amount() != null ? req.amount() : pricing.currentTotal(charge, today);

        Payment payment = new Payment();
        payment.id = UUID.randomUUID();
        payment.tenantId = charge.tenantId;
        payment.chargeId = charge.id;
        payment.amount = amount;
        payment.method = req.method();
        payment.registeredBy = ctx.userId();
        payment.persist();

        charge.paidAmount = charge.paidAmount.add(amount);
        charge.paidAt = Instant.now();
        charge.via = switch (req.method()) {
            case "cash" -> "manual_cash";
            case "card" -> "manual_card";
            case "pix" -> "manual_other"; // Pix conferido manualmente (sem PSP na Fase 2)
            default -> "manual_other";
        };
        charge.status = today.isAfter(charge.dueDate) ? "paid_late" : "paid";
        ChargeEvent.record(charge, "payment_received:manual", "user:" + ctx.userId());

        long canceled = MessageOutbox.cancelPendingOf(charge.id); // RN-031
        AuditLog.record(ctx.tenantId(), ctx.userId(), "charge.settle_manual", "charge", charge.id);
        Map<String, Object> json = toJson(charge);
        json.put("dunning_tasks_canceled", canceled);
        return json;
    }

    @POST
    @Path("/{id}/cancel")
    @Transactional
    public Map<String, Object> cancel(@PathParam("id") UUID id, @Valid ReasonRequest req) {
        return close(id, "canceled", req.reason());
    }

    @POST
    @Path("/{id}/write-off")
    @Transactional
    public Map<String, Object> writeOff(@PathParam("id") UUID id, @Valid ReasonRequest req) {
        return close(id, "written_off", req.reason());
    }

    private Map<String, Object> close(UUID id, String newStatus, String reason) {
        Charge charge = required(id);
        if (!charge.isOpen()) {
            throw ProblemException.conflict("charge-not-payable", "Cobrança não está em aberto",
                    "Estado atual: " + charge.status + " (RN-014).");
        }
        charge.status = newStatus;
        ChargeEvent.record(charge, newStatus + ":" + reason, "user:" + ctx.userId());
        MessageOutbox.cancelPendingOf(charge.id);
        AuditLog.record(ctx.tenantId(), ctx.userId(), "charge." + newStatus, "charge", charge.id);
        return toJson(charge);
    }

    private Charge required(UUID id) {
        Charge charge = Charge.findByTenant(ctx.tenantId(), id);
        if (charge == null) {
            throw new ProblemException(404, "charge-not-found", "Cobrança não encontrada", "");
        }
        return charge;
    }

    private ZoneId zoneOf(UUID tenantId) {
        Tenant tenant = Tenant.findById(tenantId);
        return ZoneId.of(tenant.timezone);
    }

    Map<String, Object> toJson(Charge c) {
        LocalDate today = LocalDate.now(zoneOf(c.tenantId));
        var json = new LinkedHashMap<String, Object>();
        json.put("id", c.id);
        json.put("payer_id", c.payerId);
        json.put("contract_id", c.contractId);
        json.put("kind", c.kind);
        json.put("competence", c.competence);
        json.put("description", c.description);
        json.put("amounts", Map.of(
                "base", c.baseAmount.toPlainString(),
                "adjustment", c.adjustment.toPlainString(),
                "paid", c.paidAmount.toPlainString(),
                "total_due_today", c.isOpen() ? pricing.currentTotal(c, today).toPlainString()
                        : c.paidAmount.toPlainString()));
        json.put("due_date", c.dueDate);
        json.put("status", c.status);
        json.put("via", c.via);
        json.put("paid_at", c.paidAt);
        var activePix = br.com.cobrazap.pix.PixDocument.activeOf(c.id);
        json.put("active_pix", activePix == null ? null : Map.of(
                "txid", activePix.txid,
                "copy_paste", activePix.copyPaste,
                "expires_at", activePix.expiresAt));
        return json;
    }
}
