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

import jakarta.persistence.Tuple;
import jakarta.ws.rs.QueryParam;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/** Painel "hoje" (RN-044) — a tela default da secretária — e visão mensal (E7/US-7.3). */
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

    /**
     * Visão mensal (doc 06 §6, US-7.3): previsto × recebido × em atraso da competência,
     * evolução dos últimos 6 meses e "recuperado pela régua" (pago em atraso após pelo menos
     * um passo da régua enviado — a prova de valor do produto, doc 11 §1).
     */
    @GET
    @Path("/monthly")
    public Map<String, Object> monthly(@QueryParam("month") String month) {
        Tenant tenant = Tenant.findById(ctx.tenantId());
        br.com.cobrazap.saasbilling.PlanLimits.checkPaidFeature(tenant, "A visão mensal");
        LocalDate ref = month == null || month.isBlank()
                ? LocalDate.now(ZoneId.of(tenant.timezone)).withDayOfMonth(1)
                : LocalDate.parse(month + "-01");

        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("month", ref.toString().substring(0, 7));
        json.put("summary", monthSummary(ref));

        // Evolução: mês corrente + 5 anteriores (mais antigo primeiro)
        List<Map<String, Object>> evolution = new java.util.ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            LocalDate m = ref.minusMonths(i);
            var point = new java.util.LinkedHashMap<String, Object>();
            point.put("month", m.toString().substring(0, 7));
            point.putAll(monthSummary(m));
            evolution.add(point);
        }
        json.put("evolution", evolution);
        return json;
    }

    /** Agregados da competência: previsto (emitido), recebido, em atraso, recuperado pela régua. */
    private Map<String, Object> monthSummary(LocalDate monthStart) {
        LocalDate monthEnd = monthStart.plusMonths(1);
        Tuple row = (Tuple) Charge.getEntityManager().createNativeQuery(
                        // previsto = tudo com vencimento no mês (menos cancelado/write-off);
                        // recebido = paid_amount do que venceu no mês; atraso = aberto vencido;
                        // recuperado pela régua (US-7.3) = pago APÓS o vencimento com ≥1 passo enviado
                        "select coalesce(sum(c.base_amount + c.adjustment), 0) as expected, "
                                + "coalesce(sum(c.paid_amount), 0) as received, "
                                + "coalesce(sum(case when c.status in ('issued','overdue') "
                                + "  and c.due_date < current_date then c.base_amount + c.adjustment end), 0) as overdue, "
                                + "coalesce(sum(case when c.status = 'paid_late' and exists ("
                                + "  select 1 from message_outbox o where o.charge_id = c.id "
                                + "  and o.status in ('sent','sent_manual')) then c.paid_amount end), 0) as recovered "
                                + "from charge c where c.tenant_id = :t "
                                + "and c.due_date >= :from and c.due_date < :to "
                                + "and c.status not in ('canceled','written_off')", Tuple.class)
                .setParameter("t", ctx.tenantId())
                .setParameter("from", monthStart)
                .setParameter("to", monthEnd)
                .getSingleResult();

        var summary = new java.util.LinkedHashMap<String, Object>();
        summary.put("expected", money(row, "expected"));
        summary.put("received", money(row, "received"));
        summary.put("overdue", money(row, "overdue"));
        summary.put("recovered_by_dunning", money(row, "recovered"));
        return summary;
    }

    private static String money(Tuple row, String alias) {
        Object value = row.get(alias);
        return (value == null ? BigDecimal.ZERO : (BigDecimal) value)
                .setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }
}
