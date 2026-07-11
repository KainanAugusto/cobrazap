package br.com.cobrazap.saasbilling;

import br.com.cobrazap.pix.PspConnection;
import br.com.cobrazap.shared.JobRun;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.value.SetArgs;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.Instant;

/**
 * Expiração do reverse trial (RN-052 → RN-054, doc 05 §4): trial vencido sem assinatura
 * cai para o piso Grátis permanente — nunca bloqueio total, dados intactos, operação
 * continua dentro do piso (10 pagadores, assistido, Pix estático).
 */
@ApplicationScoped
public class TrialExpiryJob {

    private static final Logger LOG = Logger.getLogger(TrialExpiryJob.class);

    @Inject
    RedisDataSource redis;

    /** 07:30 UTC — antes da geração de cobranças (08:00), para o dia já nascer no piso. */
    @Scheduled(cron = "0 30 7 * * ?")
    void scheduled() {
        String held = redis.value(String.class).setGet("job:trial-expiry:lease", "1",
                new SetArgs().nx().px(10 * 60 * 1000));
        if (held != null) {
            return;
        }
        runAll();
    }

    @Transactional
    public JobRun runAll() {
        JobRun run = JobRun.start("trial-expiry");
        int expired = 0;
        try {
            for (Tenant tenant : Tenant.<Tenant>list(
                    "status = 'trial' and trialEndsAt is not null and trialEndsAt < ?1", Instant.now())) {
                TenantSubscription sub = TenantSubscription.find("tenantId", tenant.id).firstResult();
                if (sub != null && !"gratis".equals(sub.plan) && sub.canceledAt == null) {
                    tenant.status = "active"; // assinou durante o trial (RN-052) — rede de segurança
                    continue;
                }
                tenant.status = "free";
                tenant.sendChannel = "assisted"; // RN-054: piso é assistido apenas
                tenant.updatedAt = Instant.now();
                // RN-054: piso opera sem PSP — conexão do trial fica desabilitada (dados preservados)
                PspConnection.update("status = 'disabled' where tenantId = ?1 and status <> 'disabled'",
                        tenant.id);
                expired++;
            }
            run.finish(true, "{\"expired\":" + expired + "}");
        } catch (Exception e) {
            LOG.error("trial-expiry falhou", e);
            run.finish(false, "{\"error\":\"" + e.getClass().getSimpleName() + "\"}");
            throw e;
        }
        return run;
    }
}
