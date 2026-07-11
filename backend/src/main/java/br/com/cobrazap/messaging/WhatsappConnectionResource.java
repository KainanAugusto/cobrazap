package br.com.cobrazap.messaging;

import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.CryptoService;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.util.Map;
import java.util.UUID;

/**
 * Conexão WhatsApp do tenant (doc 06 §1, doc 07 §2). Onboarding do MVP = manual assistido
 * (WABA + token de sistema); Embedded Signup entra depois. Conectar liga o envio automático
 * (opt-in, RN-037) — não obrigatório para operar. Piso Grátis não conecta (RN-054).
 */
@Path("/api/v1/connections/whatsapp")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class WhatsappConnectionResource {

    @Inject
    TenantContext ctx;

    @Inject
    WhatsappCredentialsCodec codec;

    @Inject
    MetaCloudSender sender;

    public record ConnectRequest(
            @NotBlank String phoneE164,
            @NotBlank String wabaId,
            @NotBlank String phoneNumberId,
            @NotBlank String accessToken) {
    }

    @GET
    public Map<String, Object> status() {
        WhatsappConnection conn = WhatsappConnection.of(ctx.tenantId());
        if (conn == null) {
            return Map.of("connected", false);
        }
        var response = new java.util.LinkedHashMap<String, Object>();
        response.put("connected", conn.isConnected());
        response.put("status", conn.status);
        response.put("phone_e164", conn.phoneE164);
        response.put("quality_rating", conn.qualityRating);
        return response;
    }

    @POST
    @RolesAllowed("owner")
    @Transactional
    public Map<String, Object> connect(@Valid ConnectRequest req) {
        // RN-054: piso Grátis opera só assistido — conectar Cloud API exige plano pago
        Tenant tenant = Tenant.findById(ctx.tenantId());
        if (tenant.isFreeFloor()) {
            throw new ProblemException(402, "trial-expired", "Recurso do plano pago",
                    "O envio automático (Cloud API) exige um plano pago. No piso Grátis a régua é "
                            + "assistida (RN-037/054). Assine para ativar.");
        }
        var credentials = new WhatsappSender.WhatsappCredentials(
                req.accessToken(), req.wabaId(), req.phoneNumberId());

        WhatsappConnection conn = WhatsappConnection.of(ctx.tenantId());
        if (conn == null) {
            conn = new WhatsappConnection();
            conn.id = UUID.randomUUID();
            conn.tenantId = ctx.tenantId();
        }
        conn.phoneE164 = req.phoneE164();
        conn.wabaId = req.wabaId();
        conn.phoneNumberId = req.phoneNumberId();
        conn.credentialsEnc = codec.encrypt(credentials);
        conn.credKeyId = CryptoService.CURRENT_KEY_ID;
        try {
            sender.healthCheck(credentials);
            conn.status = "connected";
        } catch (Exception e) {
            conn.status = "error";
        }
        conn.persist();
        AuditLog.record(ctx.tenantId(), ctx.userId(), "whatsapp.connect", "whatsapp_connection", conn.id);
        return status();
    }

    @POST
    @Path("/test")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> test() {
        WhatsappConnection conn = WhatsappConnection.of(ctx.tenantId());
        if (conn == null) {
            throw new ProblemException(409, "whatsapp-not-connected", "WhatsApp não conectado",
                    "Conecte a Cloud API primeiro (doc 07 §2).");
        }
        try {
            sender.healthCheck(codec.decrypt(conn));
            conn.status = "connected";
        } catch (Exception e) {
            conn.status = "error";
        }
        conn.persistAndFlush();
        return status();
    }
}
