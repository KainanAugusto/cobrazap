package br.com.cobrazap.reporting;

import br.com.cobrazap.shared.TenantContext;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.persistence.Tuple;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;

import java.time.LocalDate;
import java.util.List;

/**
 * Exportações CSV (doc 06 §6) — também servem a portabilidade do tenant (RN-053: dados
 * exportáveis por 90 dias após cancelamento). Filtro por vencimento (`from`/`to`, ISO-8601);
 * default = últimos 12 meses. Sem PII além do necessário (nome do pagador; doc 08).
 */
@Path("/api/v1/reports")
@Authenticated
public class ReportsResource {

    @Inject
    TenantContext ctx;

    @GET
    @Path("/charges.csv")
    @Produces("text/csv")
    public Response charges(@QueryParam("from") String from, @QueryParam("to") String to) {
        // SEM gate de plano: exportação é portabilidade (RN-053/LGPD) — disponível até no piso
        LocalDate start = from == null || from.isBlank() ? LocalDate.now().minusMonths(12) : LocalDate.parse(from);
        LocalDate end = to == null || to.isBlank() ? LocalDate.now().plusMonths(2) : LocalDate.parse(to);

        List<?> rows = tuples(
                "select p.name as pagador, c.description as descricao, c.competence as competencia, "
                        + "c.due_date as vencimento, c.base_amount as valor_base, c.adjustment as ajuste, "
                        + "c.paid_amount as valor_pago, c.status as status, c.via as via, c.paid_at as pago_em "
                        + "from charge c join payer p on p.id = c.payer_id "
                        + "where c.tenant_id = :t and c.due_date >= :from and c.due_date <= :to "
                        + "order by c.due_date, p.name", start, end);
        return csvResponse("charges.csv", rows,
                "pagador,descricao,competencia,vencimento,valor_base,ajuste,valor_pago,status,via,pago_em");
    }

    @GET
    @Path("/payments.csv")
    @Produces("text/csv")
    public Response payments(@QueryParam("from") String from, @QueryParam("to") String to) {
        // SEM gate de plano: exportação é portabilidade (RN-053/LGPD) — disponível até no piso
        LocalDate start = from == null || from.isBlank() ? LocalDate.now().minusMonths(12) : LocalDate.parse(from);
        LocalDate end = to == null || to.isBlank() ? LocalDate.now().plusDays(1) : LocalDate.parse(to);

        List<?> rows = tuples(
                "select p.name as pagador, c.description as descricao, pay.amount as valor, "
                        + "pay.method as meio, pay.e2eid as e2eid, pay.received_at as recebido_em "
                        + "from payment pay join charge c on c.id = pay.charge_id "
                        + "join payer p on p.id = c.payer_id "
                        + "where pay.tenant_id = :t and pay.received_at >= :from and pay.received_at < :to "
                        + "order by pay.received_at", start, end);
        return csvResponse("payments.csv", rows,
                "pagador,descricao,valor,meio,e2eid,recebido_em");
    }

    private List<?> tuples(String sql, LocalDate from, LocalDate to) {
        // received_at é timestamptz: LocalDate converte no driver (00:00 UTC) — suficiente p/ export
        return br.com.cobrazap.billingengine.Charge.getEntityManager()
                .createNativeQuery(sql, Tuple.class)
                .setParameter("t", ctx.tenantId())
                .setParameter("from", from)
                .setParameter("to", to)
                .getResultList();
    }

    private Response csvResponse(String filename, List<?> rows, String header) {
        StringBuilder csv = new StringBuilder(header).append("\n");
        for (Object r : rows) {
            Tuple row = (Tuple) r;
            var cells = new java.util.ArrayList<String>();
            for (var el : row.getElements()) {
                cells.add(escape(row.get(el.getAlias())));
            }
            csv.append(String.join(",", cells)).append("\n");
        }
        return Response.ok(csv.toString())
                .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                .build();
    }

    /** Escapa célula CSV (RFC 4180) e neutraliza injeção de fórmula em planilhas. */
    static String escape(Object value) {
        if (value == null) {
            return "";
        }
        String s = String.valueOf(value);
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) {
            s = "'" + s; // formula injection (OWASP): Excel/Sheets tratariam como fórmula
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
