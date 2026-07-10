package br.com.cobrazap.shared;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.util.UUID;

/** Identidade da requisição autenticada. TODA query de domínio filtra por tenantId (RN-061). */
@RequestScoped
public class TenantContext {

    @Inject
    JsonWebToken jwt;

    public UUID tenantId() {
        String claim = jwt.getClaim("tenant_id");
        return UUID.fromString(claim);
    }

    public UUID userId() {
        return UUID.fromString(jwt.getSubject());
    }

    public String role() {
        return jwt.getGroups().iterator().next();
    }
}
