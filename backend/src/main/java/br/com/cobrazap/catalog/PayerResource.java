package br.com.cobrazap.catalog;

import br.com.cobrazap.saasbilling.PlanLimits;
import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.persistence.Tuple;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** CRUD de pagadores (US-2.1): E.164, detecção de duplicado, soft delete, limite RN-054. */
@Path("/api/v1/payers")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PayerResource {

    @Inject
    TenantContext ctx;

    @Inject
    PlanLimits limits;

    @Inject
    ImportService imports;

    @Inject
    PayerAnonymizer anonymizer;

    public record PayerRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank String phone,
            @Email String email,
            @Size(max = 14) String document,
            @Size(max = 2000) String notes) {
    }

    @GET
    public List<Map<String, Object>> list(@QueryParam("q") String q,
                                          @QueryParam("page") @DefaultValue("0") int page,
                                          @QueryParam("limit") @DefaultValue("50") int limit) {
        return Payer.search(ctx.tenantId(), q, page, Math.min(limit, 200))
                .stream().map(PayerResource::toJson).toList();
    }

    @POST
    @Transactional
    public Map<String, Object> create(@Valid PayerRequest req) {
        limits.checkCanCreatePayer(ctx.tenantId()); // RN-054

        String phone = Phones.toE164Br(req.phone());
        Payer existing = Payer.findByPhone(ctx.tenantId(), phone);
        if (existing != null) {
            throw ProblemException.conflict("duplicate-payer", "Pagador já existe",
                    "Já existe um pagador com este WhatsApp: " + existing.name + ".");
        }

        Payer payer = new Payer();
        payer.id = UUID.randomUUID();
        payer.tenantId = ctx.tenantId();
        apply(payer, req, phone);
        payer.persist();
        return toJson(payer);
    }

    /** US-2.2: upload da planilha → simulação (confirmação/rollback em /imports/{id}). */
    @POST
    @Path("/import")
    @jakarta.annotation.security.RolesAllowed({"owner", "manager"})
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    public Map<String, Object> importCsv(
            @org.jboss.resteasy.reactive.RestForm("file") org.jboss.resteasy.reactive.multipart.FileUpload file)
            throws java.io.IOException {
        if (file == null) {
            throw new ProblemException(422, "file-required", "Arquivo obrigatório",
                    "Envie o CSV no campo 'file' (template no doc 07 §4).");
        }
        String content;
        if (file.fileName() != null && file.fileName().toLowerCase().endsWith(".xlsx")) {
            try (var in = java.nio.file.Files.newInputStream(file.uploadedFile())) {
                content = XlsxReader.toCsv(in);
            }
        } else {
            content = java.nio.file.Files.readString(file.uploadedFile());
        }
        ImportBatch batch = imports.simulate(ctx.tenantId(), ctx.userId(), file.fileName(), content);
        return imports.statusOf(batch);
    }

    @PUT
    @Path("/{id}")
    @Transactional
    public Map<String, Object> update(@PathParam("id") UUID id, @Valid PayerRequest req) {
        Payer payer = required(id);
        String phone = Phones.toE164Br(req.phone());
        Payer other = Payer.findByPhone(ctx.tenantId(), phone);
        if (other != null && !other.id.equals(payer.id)) {
            throw ProblemException.conflict("duplicate-payer", "Pagador já existe",
                    "Este WhatsApp já pertence a: " + other.name + ".");
        }
        apply(payer, req, phone);
        return toJson(payer);
    }

    @DELETE
    @Path("/{id}")
    @Transactional
    public Map<String, Object> softDelete(@PathParam("id") UUID id) {
        Payer payer = required(id);
        long activeContracts = Contract.count(
                "tenantId = ?1 and payerId = ?2 and status = 'active'", ctx.tenantId(), id);
        if (activeContracts > 0) {
            throw ProblemException.conflict("payer-has-active-contracts", "Pagador tem contrato ativo",
                    "Cancele ou pause os contratos deste pagador antes de removê-lo.");
        }
        payer.deletedAt = Instant.now();
        return Map.of("deleted", true);
    }

    /** LGPD (doc 08 §2): exporta os dados do pagador em JSON — direito de acesso/portabilidade. */
    @GET
    @Path("/{id}/export")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> export(@PathParam("id") UUID id) {
        Payer payer = Payer.find("tenantId = ?1 and id = ?2", ctx.tenantId(), id).firstResult();
        if (payer == null) {
            throw new ProblemException(404, "payer-not-found", "Pagador não encontrado", "");
        }
        var em = Payer.getEntityManager();
        List<Map<String, Object>> charges = em.createNativeQuery(
                        "select competence, base_amount, adjustment, fine_amount, interest_amount, "
                                + "paid_amount, due_date, status, paid_at, description "
                                + "from charge where tenant_id = :t and payer_id = :p order by due_date", Tuple.class)
                .setParameter("t", ctx.tenantId()).setParameter("p", id).getResultList()
                .stream().map(r -> tupleToMap((Tuple) r)).toList();
        List<Map<String, Object>> payments = em.createNativeQuery(
                        "select pay.amount, pay.method, pay.received_at from payment pay "
                                + "join charge c on c.id = pay.charge_id "
                                + "where c.tenant_id = :t and c.payer_id = :p order by pay.received_at", Tuple.class)
                .setParameter("t", ctx.tenantId()).setParameter("p", id).getResultList()
                .stream().map(r -> tupleToMap((Tuple) r)).toList();
        List<Map<String, Object>> messages = em.createNativeQuery(
                        "select direction, channel, template_key, body_preview, delivery, created_at "
                                + "from message_log where tenant_id = :t and payer_id = :p order by created_at", Tuple.class)
                .setParameter("t", ctx.tenantId()).setParameter("p", id).getResultList()
                .stream().map(r -> tupleToMap((Tuple) r)).toList();

        List<Map<String, Object>> contracts = Contract.<Contract>list("tenantId = ?1 and payerId = ?2",
                        ctx.tenantId(), id).stream()
                .map(c -> Map.<String, Object>of("plan_id", c.planId, "amount", c.amount,
                        "due_day", c.dueDay, "start_date", c.startDate, "status", c.status))
                .toList();

        AuditLog.record(ctx.tenantId(), ctx.userId(), "payer.export", "payer", id);
        var out = new java.util.LinkedHashMap<String, Object>();
        out.put("payer", toJson(payer));
        out.put("contracts", contracts);
        out.put("charges", charges);
        out.put("payments", payments);
        out.put("messages", messages);
        out.put("exported_at", Instant.now());
        return out;
    }

    /** LGPD (doc 08 §2): anonimiza o pagador mantendo os fatos financeiros (retenção legal). */
    @POST
    @Path("/{id}/anonymize")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> anonymize(@PathParam("id") UUID id) {
        anonymizer.anonymize(ctx.tenantId(), id);
        AuditLog.record(ctx.tenantId(), ctx.userId(), "payer.anonymize", "payer", id);
        return Map.of("anonymized", true);
    }

    private static Map<String, Object> tupleToMap(Tuple row) {
        var map = new java.util.LinkedHashMap<String, Object>();
        for (var el : row.getElements()) {
            map.put(el.getAlias(), row.get(el.getAlias()));
        }
        return map;
    }

    private Payer required(UUID id) {
        Payer payer = Payer.findActive(ctx.tenantId(), id);
        if (payer == null) {
            throw new ProblemException(404, "payer-not-found", "Pagador não encontrado", "");
        }
        return payer;
    }

    private void apply(Payer payer, PayerRequest req, String phone) {
        payer.name = req.name().trim();
        payer.phoneE164 = phone;
        payer.email = req.email() == null || req.email().isBlank() ? null : req.email().trim();
        payer.document = req.document() == null ? null : req.document().replaceAll("\\D", "");
        payer.notes = req.notes();
    }

    static Map<String, Object> toJson(Payer p) {
        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("id", p.id);
        json.put("name", p.name);
        json.put("phone_e164", p.phoneE164);
        json.put("email", p.email);
        json.put("document", p.document);
        json.put("notes", p.notes);
        json.put("wa_opt_out", p.waOptOut);
        json.put("wa_invalid", p.waInvalid);
        json.put("credit_balance", p.creditBalance);
        json.put("created_at", p.createdAt);
        return json;
    }
}
