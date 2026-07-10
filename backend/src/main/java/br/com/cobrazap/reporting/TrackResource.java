package br.com.cobrazap.reporting;

import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.TenantContext;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.util.Map;

/**
 * Rastreio de eventos de produto (US-0.4): cada clique em CTA de upgrade vira um
 * registro auditável — é o funil free→pago medido desde o dia 1 (doc 10 §2).
 */
@Path("/api/v1/track")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TrackResource {

    @Inject
    TenantContext ctx;

    public record TrackRequest(
            @NotBlank @Pattern(regexp = "[a-z0-9_.]{3,60}",
                    message = "Evento em snake_case (ex.: upgrade_cta.tasks_volume)") String event) {
    }

    @POST
    @Transactional
    public Map<String, Object> track(@Valid TrackRequest req) {
        AuditLog.record(ctx.tenantId(), ctx.userId(), "track." + req.event(), "product_event", null);
        return Map.of("tracked", true);
    }
}
