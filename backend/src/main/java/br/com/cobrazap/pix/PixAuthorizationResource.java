package br.com.cobrazap.pix;

import br.com.cobrazap.catalog.Contract;
import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Funil de adesões ao Pix Automático (doc 06 §4, RN-020..026, US-4.2). O domínio (convite,
 * token de adesão, limites de reenvio, funil, cancelamento) está completo; a criação/cancelamento
 * da recorrência NO PSP passa pela SPI {@link PixProvider} — que hoje lança
 * UnsupportedOperation até o adapter real existir.
 *
 * TODO(sandbox-asaas): quando o AsaasPixProvider implementar os métodos de Pix Automático
 *  (doc 09 §1), o convite passa a registrar a recorrência real e o /join exibe o QR do banco.
 * TODO(job-lembrete): lembrete automático 1x após 7 dias sem resposta (RN-020) — job diário
 *  no padrão dos demais (lease Redis + job_run), a criar junto do adapter real.
 */
@Path("/api/v1/pix-authorizations")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PixAuthorizationResource {

    private static final Logger LOG = Logger.getLogger(PixAuthorizationResource.class);
    /** RN-020: máx. 2 convites/mês por pagador. */
    static final int MAX_INVITES_PER_MONTH = 2;

    @Inject
    TenantContext ctx;

    @Inject
    Instance<PixProvider> providers;

    @Inject
    PspCredentialsCodec codec;

    @ConfigProperty(name = "cobrazap.public-base-url")
    String publicBaseUrl;

    public record InviteRequest(List<UUID> contractIds) {
    }

    /** RN-020: cria a recorrência (via SPI) e o convite por contrato — em lote. */
    @POST
    @Path("/invite")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> invite(InviteRequest req) {
        if (req.contractIds() == null || req.contractIds().isEmpty()) {
            throw new ProblemException(422, "contracts-required", "Contratos obrigatórios",
                    "Informe contract_ids com ao menos um contrato ativo.");
        }
        PspConnection conn = PspConnection.activeOf(ctx.tenantId());
        if (conn == null) {
            throw new ProblemException(409, "psp-not-connected", "PSP não conectado",
                    "Pix Automático exige uma conta PSP conectada (doc 07 §1).");
        }
        Tenant tenant = Tenant.findById(ctx.tenantId());

        List<Map<String, Object>> invites = new ArrayList<>();
        List<Map<String, Object>> errors = new ArrayList<>();
        for (UUID contractId : req.contractIds()) {
            try {
                invites.add(inviteOne(tenant, conn, contractId));
            } catch (ProblemException e) {
                errors.add(Map.of("contract_id", contractId, "error", e.type, "detail", e.getMessage()));
            }
        }
        return Map.of("invited", invites, "errors", errors);
    }

    private Map<String, Object> inviteOne(Tenant tenant, PspConnection conn, UUID contractId) {
        Contract contract = Contract.find("tenantId = ?1 and id = ?2 and status = 'active'",
                ctx.tenantId(), contractId).firstResult();
        if (contract == null) {
            throw new ProblemException(404, "contract-not-found", "Contrato não encontrado", "");
        }
        if (PixAuthorization.aliveOf(contractId) != null) {
            throw new ProblemException(409, "authorization-exists", "Convite/autorização já existe",
                    "Este contrato já tem uma adesão em andamento ou ativa.");
        }
        Payer payer = Payer.findActive(ctx.tenantId(), contract.payerId);
        if (payer == null || payer.waOptOut) {
            throw new ProblemException(409, "payer-unavailable", "Pagador indisponível",
                    "Pagador removido ou com opt-out do canal (RN-033).");
        }

        PixAuthorization auth = new PixAuthorization();
        auth.id = UUID.randomUUID();
        auth.tenantId = ctx.tenantId();
        auth.payerId = payer.id;
        auth.contractId = contractId;
        auth.amount = contract.amount;
        auth.joinToken = PixAuthorization.newJoinToken(); // RN-026

        // Recorrência no PSP: hoje o adapter lança UnsupportedOperation (TODO sandbox) — o
        // convite segue como 'invited' sem psp_rec_id; o /join informa "aguardando ativação".
        try {
            PixProvider provider = providerOf(conn.provider);
            auth.pspRecId = provider.createRecurrence(codec.decrypt(conn), contractId,
                    contract.amount, new PixProvider.PayerRef(payer.id.toString(), payer.name, payer.document));
            auth.status = "pending"; // criada no PSP, aguardando aceite do pagador
        } catch (UnsupportedOperationException e) {
            LOG.infof("pixauto sem adapter real (contrato %s) — convite local apenas: %s",
                    contractId, e.getMessage());
        }
        auth.persist();
        // Cada convite (original ou reenvio) vira um evento auditado — é o contador do
        // limite de 2 convites/mês por pagador (RN-020)
        AuditLog.record(ctx.tenantId(), ctx.userId(), "pixauto.invite_sent", "payer", payer.id);

        return Map.of(
                "authorization_id", auth.id,
                "contract_id", contractId,
                "status", auth.status,
                "join_url", joinUrl(auth),
                "wa_link", waLink(tenant, payer, auth));
    }

    private String joinUrl(PixAuthorization auth) {
        return publicBaseUrl + "/join/" + auth.joinToken;
    }

    /** Convite pronto no wa.me (RN-020) — mesmo texto no convite original e no reenvio. */
    private String waLink(Tenant tenant, Payer payer, PixAuthorization auth) {
        String message = firstName(payer.name) + ", ative o débito automático da sua "
                + (tenant.billingTerm == null ? "cobrança" : tenant.billingTerm) + " de R$ "
                + auth.amount.toPlainString().replace(".", ",") + ": " + joinUrl(auth)
                + " — " + tenant.name;
        return "https://wa.me/" + payer.phoneE164.replace("+", "")
                + "?text=" + URLEncoder.encode(message, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Funil de adesões (US-4.2). */
    @GET
    public List<Map<String, Object>> list(@QueryParam("status") String status) {
        var query = new StringBuilder("tenantId = ?1");
        var params = new ArrayList<Object>(List.of(ctx.tenantId()));
        if (status != null && !status.isBlank()) {
            params.add(status);
            query.append(" and status = ?2");
        }
        return PixAuthorization.<PixAuthorization>list(query + " order by invitedAt desc",
                        params.toArray())
                .stream().map(this::toJson).toList();
    }

    /** RN-020: reenvio manual, respeitando o limite de 2 convites/mês por pagador. */
    @POST
    @Path("/{id}/resend-invite")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> resendInvite(@PathParam("id") UUID id) {
        PixAuthorization auth = required(id);
        if (!auth.status.equals("invited") && !auth.status.equals("pending")) {
            throw new ProblemException(409, "authorization-not-invitable", "Adesão não reenviável",
                    "Estado atual: " + auth.status + ".");
        }
        // RN-020: conta EVENTOS de convite (original + reenvios) do pagador nos últimos 30 dias
        long invitesThisMonth = AuditLog.count(
                "tenantId = ?1 and action = 'pixauto.invite_sent' and entityId = ?2 and createdAt >= ?3",
                ctx.tenantId(), auth.payerId, Instant.now().minus(30, ChronoUnit.DAYS));
        if (invitesThisMonth >= MAX_INVITES_PER_MONTH) {
            throw new ProblemException(429, "invite-limit", "Limite de convites",
                    "Máximo de " + MAX_INVITES_PER_MONTH + " convites/mês por pagador (RN-020).");
        }
        auth.invitedAt = Instant.now();
        AuditLog.record(ctx.tenantId(), ctx.userId(), "pixauto.invite_sent", "payer", auth.payerId);
        return toJson(auth);
    }

    /** RN-005/024: cancela a recorrência. Com recorrência no PSP, exige o adapter real. */
    @POST
    @Path("/{id}/cancel")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> cancel(@PathParam("id") UUID id) {
        PixAuthorization auth = required(id);
        if (auth.pspRecId != null) {
            // Nunca marcar revogada localmente sem cancelar no PSP (o débito continuaria!)
            PspConnection conn = PspConnection.activeOf(ctx.tenantId());
            if (conn == null) {
                throw new ProblemException(409, "psp-not-connected", "PSP não conectado",
                        "Reconecte o PSP para cancelar a recorrência registrada nele.");
            }
            try {
                providerOf(conn.provider).cancelRecurrence(codec.decrypt(conn), auth.pspRecId);
            } catch (UnsupportedOperationException e) {
                throw new ProblemException(501, "pixauto-pending-psp", "Adapter PSP pendente",
                        PixProvider.PIXAUTO_PENDING);
            }
        }
        auth.status = "revoked";
        auth.revokedAt = Instant.now();
        AuditLog.record(ctx.tenantId(), ctx.userId(), "pixauto.cancel", "pix_authorization", auth.id);
        return toJson(auth);
    }

    private PixAuthorization required(UUID id) {
        PixAuthorization auth = PixAuthorization
                .find("tenantId = ?1 and id = ?2", ctx.tenantId(), id).firstResult();
        if (auth == null) {
            throw new ProblemException(404, "authorization-not-found", "Adesão não encontrada", "");
        }
        return auth;
    }

    private PixProvider providerOf(String id) {
        return providers.stream().filter(p -> p.providerId().equals(id)).findFirst().orElseThrow();
    }

    private Map<String, Object> toJson(PixAuthorization auth) {
        Payer payer = Payer.findById(auth.payerId);
        Tenant tenant = Tenant.findById(auth.tenantId);
        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("id", auth.id);
        json.put("contract_id", auth.contractId);
        json.put("payer", payer == null ? null : Map.of("id", payer.id, "name", payer.name));
        json.put("amount", auth.amount.toPlainString());
        json.put("status", auth.status);
        json.put("invited_at", auth.invitedAt);
        json.put("activated_at", auth.activatedAt);
        // Reabrir o convite no funil (US-4.2): mesmo link do convite original
        boolean invitable = auth.status.equals("invited") || auth.status.equals("pending");
        json.put("join_url", invitable ? joinUrl(auth) : null);
        json.put("wa_link", invitable && payer != null ? waLink(tenant, payer, auth) : null);
        return json;
    }

    static String firstName(String full) {
        int space = full.indexOf(' ');
        return space > 0 ? full.substring(0, space) : full;
    }
}
