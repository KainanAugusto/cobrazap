package br.com.cobrazap.catalog;

import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Contratos (RN-002..006). Escrita restrita a owner/manager (RN-060).
 * Efeitos sobre cobranças futuras/abertas (RN-004/005/006) são aplicados pelo
 * motor de cobrança na Fase 2 — aqui vive a máquina de estados do contrato.
 */
@Path("/api/v1/contracts")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ContractResource {

    @Inject
    TenantContext ctx;

    public record ContractRequest(
            @NotNull UUID payerId,
            @NotNull UUID planId,
            @DecimalMin("0.01") BigDecimal amount,          // null = valor do plano (RN-002)
            @NotNull @Min(1) @Max(28) Integer dueDay,       // RN-002
            LocalDate startDate,
            String billingMode) {
    }

    public record CancelRequest(@NotBlank String reason) {
    }

    public record ChangeAmountRequest(@NotNull @DecimalMin("0.01") BigDecimal newAmount) {
    }

    @GET
    public List<Map<String, Object>> list(@QueryParam("status") String status) {
        return Contract.listByTenant(ctx.tenantId(), status).stream().map(ContractResource::toJson).toList();
    }

    @POST
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> create(@Valid ContractRequest req) {
        Payer payer = Payer.findActive(ctx.tenantId(), req.payerId());
        if (payer == null) {
            throw new ProblemException(404, "payer-not-found", "Pagador não encontrado", "");
        }
        Plan plan = Plan.findByTenant(ctx.tenantId(), req.planId());
        if (plan == null || !plan.isActive) {
            throw new ProblemException(404, "plan-not-found", "Plano não encontrado ou inativo", "");
        }
        String mode = req.billingMode() == null ? "manual" : req.billingMode();
        if (!mode.equals("manual") && !mode.equals("auto")) {
            throw new ProblemException(422, "invalid-billing-mode", "Modo de cobrança inválido",
                    "Use 'manual' (régua) ou 'auto' (Pix Automático quando houver autorização).");
        }

        Contract contract = new Contract();
        contract.id = UUID.randomUUID();
        contract.tenantId = ctx.tenantId();
        contract.payerId = payer.id;
        contract.planId = plan.id;
        contract.amount = req.amount() != null ? req.amount() : plan.amount; // RN-002
        contract.dueDay = req.dueDay().shortValue();
        contract.startDate = req.startDate() != null ? req.startDate() : LocalDate.now();
        contract.billingMode = mode;
        contract.persist();
        return toJson(contract);
    }

    /** RN-004: pausa — não gera novas cobranças; as emitidas permanecem. */
    @POST
    @Path("/{id}/pause")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> pause(@PathParam("id") UUID id) {
        Contract contract = requiredInStatus(id, "active",
                "Só é possível pausar um contrato ativo.");
        contract.status = "paused";
        contract.pausedAt = Instant.now();
        AuditLog.record(ctx.tenantId(), ctx.userId(), "contract.pause", "contract", id);
        return toJson(contract);
    }

    /** RN-004: retomada — ciclo reativa no próximo vencimento (motor, Fase 2). */
    @POST
    @Path("/{id}/resume")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> resume(@PathParam("id") UUID id) {
        Contract contract = requiredInStatus(id, "paused",
                "Só é possível retomar um contrato pausado.");
        contract.status = "active";
        contract.pausedAt = null;
        AuditLog.record(ctx.tenantId(), ctx.userId(), "contract.resume", "contract", id);
        return toJson(contract);
    }

    /** RN-005: cancela futuras não emitidas; abertas permanecem cobráveis (efeito no motor, Fase 2). */
    @POST
    @Path("/{id}/cancel")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> cancel(@PathParam("id") UUID id, @Valid CancelRequest req) {
        Contract contract = required(id);
        if (contract.status.equals("canceled")) {
            throw ProblemException.conflict("contract-already-canceled", "Contrato já cancelado", "");
        }
        contract.status = "canceled";
        contract.canceledAt = Instant.now();
        contract.cancelReason = req.reason();
        AuditLog.record(ctx.tenantId(), ctx.userId(), "contract.cancel", "contract", id);
        return toJson(contract);
    }

    /** RN-006: reajuste vale a partir do próximo ciclo NÃO emitido (o motor lê o valor na geração). */
    @POST
    @Path("/{id}/change-amount")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> changeAmount(@PathParam("id") UUID id, @Valid ChangeAmountRequest req) {
        Contract contract = required(id);
        if (contract.status.equals("canceled")) {
            throw ProblemException.conflict("contract-canceled", "Contrato cancelado",
                    "Não é possível reajustar um contrato cancelado.");
        }
        contract.amount = req.newAmount();
        AuditLog.record(ctx.tenantId(), ctx.userId(), "contract.change_amount", "contract", id);
        return toJson(contract);
    }

    private Contract required(UUID id) {
        Contract contract = Contract.findByTenant(ctx.tenantId(), id);
        if (contract == null) {
            throw new ProblemException(404, "contract-not-found", "Contrato não encontrado", "");
        }
        return contract;
    }

    private Contract requiredInStatus(UUID id, String status, String message) {
        Contract contract = required(id);
        if (!contract.status.equals(status)) {
            throw ProblemException.conflict("invalid-contract-status", "Transição inválida", message);
        }
        return contract;
    }

    static Map<String, Object> toJson(Contract c) {
        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("id", c.id);
        json.put("payer_id", c.payerId);
        json.put("plan_id", c.planId);
        json.put("amount", c.amount);
        json.put("due_day", c.dueDay);
        json.put("start_date", c.startDate);
        json.put("billing_mode", c.billingMode);
        json.put("status", c.status);
        json.put("cancel_reason", c.cancelReason);
        json.put("created_at", c.createdAt);
        return json;
    }
}
