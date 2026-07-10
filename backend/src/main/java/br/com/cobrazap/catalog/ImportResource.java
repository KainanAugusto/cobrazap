package br.com.cobrazap.catalog;

import br.com.cobrazap.shared.TenantContext;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.util.Map;
import java.util.UUID;

/** Acompanhamento/confirmação/rollback de importações (doc 06 §2). Upload em PayerResource. */
@Path("/api/v1/imports")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
public class ImportResource {

    @Inject
    TenantContext ctx;

    @Inject
    ImportService imports;

    @GET
    @Path("/{id}")
    public Map<String, Object> status(@PathParam("id") UUID id) {
        return imports.statusOf(imports.required(ctx.tenantId(), id));
    }

    @POST
    @Path("/{id}/confirm")
    @RolesAllowed({"owner", "manager"})
    public Map<String, Object> confirm(@PathParam("id") UUID id) {
        return imports.confirm(ctx.tenantId(), ctx.userId(), id);
    }

    @POST
    @Path("/{id}/rollback")
    @RolesAllowed({"owner", "manager"})
    public Map<String, Object> rollback(@PathParam("id") UUID id) {
        return imports.rollback(ctx.tenantId(), ctx.userId(), id);
    }
}
