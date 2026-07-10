package br.com.cobrazap.catalog;

import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Planos de mensalidade (RN-001). Escrita restrita a owner/manager —
 * staff não altera planos (RN-060). Limites legais de multa/juros validados (RN-012).
 */
@Path("/api/v1/plans")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PlanResource {

    @Inject
    TenantContext ctx;

    public record PlanRequest(
            @NotBlank @Size(max = 80) String name,
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @DecimalMin("0.00") @DecimalMax(value = "2.00", message = "Multa máxima permitida: 2%") BigDecimal finePct,
            @DecimalMin("0.00") @DecimalMax(value = "1.00", message = "Juros máximos permitidos: 1% a.m.") BigDecimal interestPctMonth,
            @DecimalMin("0.00") BigDecimal punctualityDiscount,
            Boolean isActive) {
    }

    @GET
    public List<Map<String, Object>> list() {
        return Plan.listByTenant(ctx.tenantId()).stream().map(PlanResource::toJson).toList();
    }

    @POST
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> create(@Valid PlanRequest req) {
        if (Plan.count("tenantId = ?1 and name = ?2", ctx.tenantId(), req.name().trim()) > 0) {
            throw ProblemException.conflict("duplicate-plan", "Plano já existe",
                    "Já existe um plano com este nome.");
        }
        Plan plan = new Plan();
        plan.id = UUID.randomUUID();
        plan.tenantId = ctx.tenantId();
        apply(plan, req);
        plan.persist();
        return toJson(plan);
    }

    @PUT
    @Path("/{id}")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> update(@PathParam("id") UUID id, @Valid PlanRequest req) {
        Plan plan = Plan.findByTenant(ctx.tenantId(), id);
        if (plan == null) {
            throw new ProblemException(404, "plan-not-found", "Plano não encontrado", "");
        }
        apply(plan, req);
        return toJson(plan);
    }

    private void apply(Plan plan, PlanRequest req) {
        plan.name = req.name().trim();
        plan.amount = req.amount();
        plan.finePct = req.finePct();
        plan.interestPctMonth = req.interestPctMonth();
        plan.punctualityDiscount = req.punctualityDiscount();
        if (req.isActive() != null) {
            plan.isActive = req.isActive();
        }
    }

    static Map<String, Object> toJson(Plan p) {
        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("id", p.id);
        json.put("name", p.name);
        json.put("amount", p.amount);
        json.put("periodicity", p.periodicity);
        json.put("fine_pct", p.finePct);
        json.put("interest_pct_month", p.interestPctMonth);
        json.put("punctuality_discount", p.punctualityDiscount);
        json.put("is_active", p.isActive);
        return json;
    }
}
