package br.com.cobrazap.billingengine;

import br.com.cobrazap.catalog.Contract;
import br.com.cobrazap.catalog.Plan;
import br.com.cobrazap.saasbilling.PlanLimits;
import br.com.cobrazap.saasbilling.TenantSubscription;
import br.com.cobrazap.shared.JobRun;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.value.SetArgs;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.UUID;

/**
 * Job diário de geração de cobranças (RN-010/011): 1 cobrança por contrato+competência
 * com antecedência lead_days (default 10). Idempotente (chave única + verificação),
 * lease Redis (doc 04 §4), execução registrada em job_run.
 */
@ApplicationScoped
public class ChargeGenerationJob {

    private static final Logger LOG = Logger.getLogger(ChargeGenerationJob.class);
    public static final int DEFAULT_LEAD_DAYS = 10;

    @Inject
    RedisDataSource redis;

    /** 08:00 UTC ≈ 05:00 BRT (MVP Brasil; janela por timezone de tenant na v1.1). */
    @Scheduled(cron = "0 0 8 * * ?")
    void scheduled() {
        var values = redis.value(String.class);
        String acquired = values.setGet("job:charge-generation:lease", "1",
                new SetArgs().nx().px(10 * 60 * 1000));
        if (acquired != null) {
            LOG.info("charge-generation: lease em uso, pulando execução");
            return;
        }
        runAll();
    }

    @Transactional
    public JobRun runAll() {
        JobRun run = JobRun.start("charge-generation");
        int created = 0;
        int skippedQuota = 0;
        try {
            for (Tenant tenant : Tenant.<Tenant>list("status in ('trial','active','past_due')")) {
                LocalDate today = LocalDate.now(ZoneId.of(tenant.timezone));
                TenantSubscription sub = TenantSubscription.find("tenantId", tenant.id).firstResult();
                boolean isFree = sub != null && "gratis".equals(sub.plan);

                for (Contract contract : Contract.<Contract>list(
                        "tenantId = ?1 and status = 'active'", tenant.id)) {
                    LocalDate due = nextDueDate(contract.dueDay, today);
                    if (due.isBefore(contract.startDate)
                            || due.isAfter(today.plusDays(DEFAULT_LEAD_DAYS))) {
                        continue;
                    }
                    LocalDate competence = due.withDayOfMonth(1);
                    if (Charge.count("contractId = ?1 and competence = ?2",
                            contract.id, competence) > 0) {
                        continue; // RN-010: idempotência
                    }
                    // RN-054: Grátis emite até 50/mês — nunca cancela as existentes
                    if (isFree && monthUsage(tenant.id, today) >= PlanLimits.FREE_MAX_CHARGES_PER_MONTH) {
                        skippedQuota++;
                        continue;
                    }

                    Charge charge = new Charge();
                    charge.id = UUID.randomUUID();
                    charge.tenantId = tenant.id;
                    charge.contractId = contract.id;
                    charge.payerId = contract.payerId;
                    charge.competence = competence;
                    charge.baseAmount = contract.amount; // RN-006: valor lido na geração
                    charge.dueDate = due;
                    charge.description = describe(contract, competence);
                    charge.persist();
                    ChargeEvent.record(charge, "created", "system");
                    incrementUsage(tenant.id, today);
                    created++;
                }

                // RN-012/014: emitidas vencidas viram overdue (multa/juros calculados na exibição)
                Charge.update("status = 'overdue' where tenantId = ?1 "
                        + "and status in ('scheduled','issued') and dueDate < ?2", tenant.id, today);
            }
            run.finish(true, "{\"created\":" + created + ",\"skipped_quota\":" + skippedQuota + "}");
        } catch (Exception e) {
            LOG.error("charge-generation falhou", e);
            run.finish(false, "{\"error\":\"" + e.getClass().getSimpleName() + "\"}");
            throw e;
        }
        return run;
    }

    /** Próximo vencimento ≥ hoje para o dia de vencimento do contrato (RN-002: 1–28). */
    static LocalDate nextDueDate(short dueDay, LocalDate today) {
        LocalDate candidate = today.withDayOfMonth(dueDay);
        return candidate.isBefore(today) ? candidate.plusMonths(1) : candidate;
    }

    private static String describe(Contract contract, LocalDate competence) {
        Plan plan = Plan.findById(contract.planId);
        String month = competence.getMonth().getDisplayName(TextStyle.FULL, Locale.of("pt", "BR"));
        String label = month.substring(0, 1).toUpperCase(Locale.ROOT) + month.substring(1);
        return "Mensalidade " + label + "/" + competence.getYear()
                + (plan != null ? " — " + plan.name : "");
    }

    private long monthUsage(UUID tenantId, LocalDate today) {
        Number count = (Number) Charge.getEntityManager()
                .createNativeQuery("select coalesce(charges_issued,0) from usage_counter "
                        + "where tenant_id = :tenant and month = :month")
                .setParameter("tenant", tenantId)
                .setParameter("month", today.withDayOfMonth(1))
                .getResultStream().findFirst().orElse(0);
        return count.longValue();
    }

    private void incrementUsage(UUID tenantId, LocalDate today) {
        Charge.getEntityManager()
                .createNativeQuery("insert into usage_counter (tenant_id, month, charges_issued) "
                        + "values (:tenant, :month, 1) "
                        + "on conflict (tenant_id, month) do update "
                        + "set charges_issued = usage_counter.charges_issued + 1")
                .setParameter("tenant", tenantId)
                .setParameter("month", today.withDayOfMonth(1))
                .executeUpdate();
    }
}
