package br.com.cobrazap.tenancy;

import io.quarkus.security.Authenticated;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.util.Map;
import java.util.UUID;

/** GET /me — usuário + tenant + papel (doc 06 §1). */
@Path("/api/v1/me")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
public class MeResource {

    final JsonWebToken jwt;

    public MeResource(JsonWebToken jwt) {
        this.jwt = jwt;
    }

    @GET
    public Map<String, Object> me() {
        AppUser user = AppUser.findById(UUID.fromString(jwt.getSubject()));
        Tenant tenant = Tenant.findById(user.tenantId);
        var tenantJson = new java.util.LinkedHashMap<String, Object>();
        tenantJson.put("id", tenant.id);
        tenantJson.put("name", tenant.name);
        tenantJson.put("segment", tenant.segment == null ? "" : tenant.segment);
        tenantJson.put("status", tenant.status);
        tenantJson.put("send_channel", tenant.sendChannel);
        tenantJson.put("timezone", tenant.timezone);
        tenantJson.put("trial_ends_at", tenant.trialEndsAt);
        tenantJson.put("trial_days_left", tenant.trialDaysLeft());
        return Map.of(
                "user", Map.of("id", user.id, "name", user.name, "email", user.email, "role", user.role),
                "tenant", tenantJson);
    }
}
