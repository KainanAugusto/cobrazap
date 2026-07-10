package br.com.cobrazap.reporting;

import br.com.cobrazap.billingengine.Charge;
import br.com.cobrazap.messaging.MessageOutbox;
import br.com.cobrazap.shared.TenantContext;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

/** Painel "hoje" (RN-044) — a tela default da secretária. */
@Path("/api/v1/dashboard")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
public class DashboardResource {

    @Inject
    TenantContext ctx;

    @GET
    @Path("/today")
    public Map<String, Object> today() {
        Tenant tenant = Tenant.findById(ctx.tenantId());
        ZoneId zone = ZoneId.of(tenant.timezone);
        LocalDate today = LocalDate.now(zone);
        Instant startOfDay = today.atStartOfDay(zone).toInstant();

        long dueToday = Charge.count(
                "tenantId = ?1 and dueDate = ?2 and status in ('scheduled','issued','overdue')",
                ctx.tenantId(), today);
        long overdue = Charge.count(
                "tenantId = ?1 and status = 'overdue'", ctx.tenantId());
        long paidToday = Charge.count(
                "tenantId = ?1 and status in ('paid','paid_late') and paidAt >= ?2",
                ctx.tenantId(), startOfDay);
        long tasksPending = MessageOutbox.count(
                "tenantId = ?1 and status = 'awaiting_manual'", ctx.tenantId());

        return Map.of(
                "date", today.toString(),
                "due_today", dueToday,
                "overdue", overdue,
                "paid_today", paidToday,
                "send_tasks_pending", tasksPending);
    }
}
