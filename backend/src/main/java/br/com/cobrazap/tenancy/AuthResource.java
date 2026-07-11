package br.com.cobrazap.tenancy;

import br.com.cobrazap.saasbilling.TenantSubscription;
import br.com.cobrazap.shared.ProblemException;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.core.MediaType;

import java.util.Map;
import java.util.UUID;

/**
 * Registro e autenticação (doc 06 §1).
 * Registro cria tenant + owner no trial de 14 dias (RN-052) — canal assistido por default (RN-037);
 * expirou sem assinar → piso Grátis permanente (RN-054, TrialExpiryJob).
 */
@Path("/api/v1/auth")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class AuthResource {

    @Inject
    PasswordService passwords;

    @Inject
    TokenService tokens;

    @Inject
    br.com.cobrazap.dunning.TenantDefaults defaults;

    public record RegisterRequest(
            @NotBlank @Size(max = 120) String tenantName,
            @Size(max = 40) String segment,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Email String email,
            @NotBlank @Size(min = 8, max = 200) String password) {
    }

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
    }

    @POST
    @Path("/register")
    @Transactional
    public Map<String, Object> register(@Valid RegisterRequest req) {
        // E-mail globalmente único no registro (schema permite por tenant; convites de equipe virão no E1/US-1.2)
        if (AppUser.count("lower(email) = lower(?1)", req.email()) > 0) {
            throw ProblemException.conflict("email-in-use", "E-mail já cadastrado",
                    "Já existe uma conta com este e-mail. Use a tela de login.");
        }

        Tenant tenant = new Tenant();
        tenant.id = UUID.randomUUID();
        tenant.name = req.tenantName();
        tenant.segment = req.segment();
        tenant.billingTerm = Segments.defaultTerm(req.segment()); // termo por segmento (doc 01)
        tenant.status = "trial"; // RN-052: reverse trial — tudo liberado, sem cartão
        tenant.trialEndsAt = java.time.Instant.now().plus(
                br.com.cobrazap.saasbilling.PlanLimits.TRIAL_DAYS, java.time.temporal.ChronoUnit.DAYS);
        tenant.persist();

        TenantSubscription.gratis(tenant.id).persist(); // piso permanente já garantido no cadastro (doc 05 §4)
        defaults.seed(tenant.id); // régua default + templates pt-BR (RN-030)

        AppUser owner = new AppUser();
        owner.id = UUID.randomUUID();
        owner.tenantId = tenant.id;
        owner.name = req.name();
        owner.email = req.email();
        owner.passwordHash = passwords.hash(req.password());
        owner.role = "owner"; // RN-060
        owner.persist();

        var pair = tokens.issue(owner);
        return authResponse(owner, tenant, pair);
    }

    @POST
    @Path("/login")
    public Map<String, Object> login(@Valid LoginRequest req) {
        AppUser user = AppUser.findActiveByEmail(req.email());
        if (user == null || !passwords.verify(user.passwordHash, req.password())) {
            // Mensagem única — sem enumeração de contas (doc 08 §4)
            throw ProblemException.unauthorized("E-mail ou senha incorretos.");
        }
        Tenant tenant = Tenant.findById(user.tenantId);
        var pair = tokens.issue(user);
        return authResponse(user, tenant, pair);
    }

    @POST
    @Path("/refresh")
    public Map<String, Object> refresh(@Valid RefreshRequest req) {
        var pair = tokens.rotate(req.refreshToken());
        return Map.of(
                "access_token", pair.accessToken(),
                "refresh_token", pair.refreshToken(),
                "expires_in", pair.expiresInSeconds());
    }

    private Map<String, Object> authResponse(AppUser user, Tenant tenant, TokenService.TokenPair pair) {
        var tenantJson = new java.util.LinkedHashMap<String, Object>();
        tenantJson.put("id", tenant.id);
        tenantJson.put("name", tenant.name);
        tenantJson.put("send_channel", tenant.sendChannel);
        tenantJson.put("status", tenant.status);
        tenantJson.put("trial_ends_at", tenant.trialEndsAt);
        tenantJson.put("trial_days_left", tenant.trialDaysLeft());
        return Map.of(
                "access_token", pair.accessToken(),
                "refresh_token", pair.refreshToken(),
                "expires_in", pair.expiresInSeconds(),
                "user", Map.of("id", user.id, "name", user.name, "email", user.email, "role", user.role),
                "tenant", tenantJson);
    }
}
