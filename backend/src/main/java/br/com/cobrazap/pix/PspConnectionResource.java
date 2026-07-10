package br.com.cobrazap.pix;

import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.CryptoService;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.inject.Instance;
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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Conexão PSP do tenant (doc 06 §1, doc 07 §1.1): credenciais são DELE (ADR-1),
 * cifradas em repouso; teste de saúde via SPI. Escrita restrita a owner (RN-060).
 */
@Path("/api/v1/connections/psp")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PspConnectionResource {

    @Inject
    TenantContext ctx;

    @Inject
    CryptoService crypto;

    @Inject
    ObjectMapper json;

    @Inject
    Instance<PixProvider> providers;

    public record ConnectRequest(
            @NotBlank String provider,
            @NotBlank String clientId,
            @NotBlank String clientSecret,
            String certP12Base64,
            @NotBlank String pixKey) {
    }

    @GET
    public Map<String, Object> status() {
        PspConnection conn = PspConnection.find("tenantId", ctx.tenantId()).firstResult();
        if (conn == null) {
            return Map.of("connected", false);
        }
        var response = new java.util.LinkedHashMap<String, Object>();
        response.put("connected", conn.status.equals("ok"));
        response.put("provider", conn.provider);
        response.put("status", conn.status);
        response.put("pix_key", conn.pixKey);
        response.put("last_check_at", conn.lastCheckAt);
        response.put("last_error", conn.lastError);
        return response;
    }

    @POST
    @RolesAllowed("owner")
    @Transactional
    public Map<String, Object> connect(@Valid ConnectRequest req) {
        PixProvider provider = providerOf(req.provider());

        PspConnection conn = PspConnection.of(ctx.tenantId(), req.provider());
        if (conn == null) {
            conn = new PspConnection();
            conn.id = UUID.randomUUID();
            conn.tenantId = ctx.tenantId();
            conn.provider = req.provider();
        }
        var credentials = new PixProvider.PspCredentials(
                req.clientId(), req.clientSecret(), req.certP12Base64(), req.pixKey());
        try {
            conn.credentialsEnc = crypto.encrypt(json.writeValueAsString(credentials));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        conn.credKeyId = CryptoService.CURRENT_KEY_ID;
        conn.pixKey = req.pixKey();
        conn.lastCheckAt = Instant.now();
        try {
            provider.healthCheck(credentials);
            conn.status = "ok";
            conn.lastError = null;
        } catch (Exception e) {
            conn.status = "error";
            conn.lastError = e.getMessage();
        }
        conn.persist();
        AuditLog.record(ctx.tenantId(), ctx.userId(), "psp.connect", "psp_connection", conn.id);
        return status();
    }

    /** Revalida a conexão existente (doc 06: POST /connections/psp/test). */
    @POST
    @Path("/test")
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> test() {
        PspConnection conn = PspConnection.find("tenantId", ctx.tenantId()).firstResult();
        if (conn == null) {
            throw new ProblemException(409, "psp-not-connected", "PSP não conectado",
                    "Conecte sua conta Pix primeiro (doc 07 §1.1).");
        }
        PixProvider provider = providerOf(conn.provider);
        conn.lastCheckAt = Instant.now();
        try {
            provider.healthCheck(readCredentials(conn));
            conn.status = "ok";
            conn.lastError = null;
        } catch (Exception e) {
            conn.status = "error";
            conn.lastError = e.getMessage();
        }
        return status();
    }

    PixProvider.PspCredentials readCredentials(PspConnection conn) {
        try {
            return json.readValue(crypto.decrypt(conn.credentialsEnc), PixProvider.PspCredentials.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private PixProvider providerOf(String id) {
        return providers.stream()
                .filter(p -> p.providerId().equals(id))
                .findFirst()
                .orElseThrow(() -> new ProblemException(422, "unknown-provider", "PSP não suportado",
                        "Providers disponíveis: efi (Asaas na v1.1)."));
    }
}
