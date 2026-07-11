package br.com.cobrazap.pix;

import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.CryptoService;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import br.com.cobrazap.tenancy.Tenant;
import com.fasterxml.jackson.annotation.JsonProperty;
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
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Conexão PSP do tenant (doc 06 §1, doc 07 §1.1): credenciais são DELE (ADR-1),
 * cifradas em repouso; teste de saúde via SPI. Escrita restrita a owner (RN-060).
 * Payload por provider: Asaas = {@code {provider:"asaas", api_key, pix_key}} (só API key,
 * self-service); Efí = {@code {provider:"efi", client_id, client_secret, cert_p12_base64, pix_key}}.
 */
@Path("/api/v1/connections/psp")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PspConnectionResource {

    private static final Logger LOG = Logger.getLogger(PspConnectionResource.class);

    @Inject
    TenantContext ctx;

    @Inject
    PspCredentialsCodec codec;

    @Inject
    Instance<PixProvider> providers;

    @ConfigProperty(name = "cobrazap.public-base-url")
    String publicBaseUrl;

    public record ConnectRequest(
            @NotBlank String provider,
            @JsonProperty("api_key") String apiKey,
            @JsonProperty("client_id") String clientId,
            @JsonProperty("client_secret") String clientSecret,
            @JsonProperty("cert_p12_base64") String certP12Base64,
            @JsonProperty("pix_key") @NotBlank String pixKey) {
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
        // RN-054: o piso Grátis opera só com Pix estático local — conectar PSP exige assinar
        Tenant tenant = Tenant.findById(ctx.tenantId());
        if (tenant.isFreeFloor()) {
            throw new ProblemException(402, "trial-expired", "Recurso do plano pago",
                    "Conectar uma conta Pix exige um plano pago. No piso Grátis o Pix é estático "
                            + "local (RN-054). Assine para ligar o QR dinâmico e a baixa automática.");
        }
        PixProvider provider = providerOf(req.provider());
        PixProvider.PspCredentials credentials = credentialsFor(req);

        PspConnection conn = PspConnection.of(ctx.tenantId(), req.provider());
        if (conn == null) {
            conn = new PspConnection();
            conn.id = UUID.randomUUID();
            conn.tenantId = ctx.tenantId();
            conn.provider = req.provider();
        }
        conn.credentialsEnc = codec.encrypt(credentials);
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
        if ("ok".equals(conn.status)) {
            registerWebhookBestEffort(provider, credentials, req.pixKey());
        }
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
            provider.healthCheck(codec.decrypt(conn));
            conn.status = "ok";
            conn.lastError = null;
        } catch (Exception e) {
            conn.status = "error";
            conn.lastError = e.getMessage();
        }
        return status();
    }

    private PixProvider.PspCredentials credentialsFor(ConnectRequest req) {
        if ("asaas".equals(req.provider())) {
            if (req.apiKey() == null || req.apiKey().isBlank()) {
                throw new ProblemException(422, "missing-credentials", "API key obrigatória",
                        "O Asaas conecta com uma única API key (Painel Asaas → Integrações → API).");
            }
            return PixProvider.PspCredentials.asaas(req.apiKey(), req.pixKey());
        }
        if ("efi".equals(req.provider())) {
            if (req.clientId() == null || req.clientId().isBlank()
                    || req.clientSecret() == null || req.clientSecret().isBlank()) {
                throw new ProblemException(422, "missing-credentials", "Credenciais Efí incompletas",
                        "Efí exige client_id, client_secret e o certificado P12 (cert_p12_base64).");
            }
            return PixProvider.PspCredentials.efi(req.clientId(), req.clientSecret(),
                    req.certP12Base64(), req.pixKey());
        }
        throw unknownProvider();
    }

    private void registerWebhookBestEffort(PixProvider provider,
                                           PixProvider.PspCredentials credentials, String pixKey) {
        // Falha no registro do webhook não invalida a conexão: a reconciliação diária (RN-040) cobre
        try {
            provider.registerWebhook(credentials, pixKey,
                    publicBaseUrl + "/webhooks/" + provider.providerId() + "/pix");
        } catch (Exception e) {
            LOG.warnf("registro de webhook %s falhou (conciliação diária cobre): %s",
                    provider.providerId(), e.getMessage());
        }
    }

    private PixProvider providerOf(String id) {
        return providers.stream()
                .filter(p -> p.providerId().equals(id))
                .findFirst()
                .orElseThrow(this::unknownProvider);
    }

    private ProblemException unknownProvider() {
        return new ProblemException(422, "unknown-provider", "PSP não suportado",
                "Providers disponíveis: asaas (padrão, self-service) e efi (avançado, mTLS).");
    }
}
