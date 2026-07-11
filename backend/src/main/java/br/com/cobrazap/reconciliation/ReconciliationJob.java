package br.com.cobrazap.reconciliation;

import br.com.cobrazap.billingengine.Charge;
import br.com.cobrazap.pix.PixDocument;
import br.com.cobrazap.pix.PixProvider;
import br.com.cobrazap.pix.PspConnection;
import br.com.cobrazap.pix.PspCredentialsCodec;
import br.com.cobrazap.shared.JobRun;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.value.SetArgs;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.LocalDate;

/**
 * Rede de segurança da liquidação (RN-040): 1x/dia confere no PSP as cobranças abertas
 * com vencimento ±5 dias — webhook perdido não pode significar pagamento perdido.
 */
@ApplicationScoped
public class ReconciliationJob {

    private static final Logger LOG = Logger.getLogger(ReconciliationJob.class);

    @Inject
    RedisDataSource redis;

    @Inject
    Instance<PixProvider> providers;

    @Inject
    PspCredentialsCodec credentials;

    @Inject
    PaymentIngestService ingest;

    /** 08:30 UTC, após geração e régua. */
    @Scheduled(cron = "0 30 8 * * ?")
    void scheduled() {
        String held = redis.value(String.class).setGet("job:reconciliation:lease", "1",
                new SetArgs().nx().px(10 * 60 * 1000));
        if (held != null) {
            return;
        }
        runAll();
    }

    @Transactional
    public JobRun runAll() {
        JobRun run = JobRun.start("reconciliation");
        int settled = 0;
        int checked = 0;
        try {
            LocalDate today = LocalDate.now();
            for (Charge charge : Charge.<Charge>list(
                    "status in ('issued','overdue') and dueDate between ?1 and ?2",
                    today.minusDays(5), today.plusDays(5))) {
                PixDocument doc = PixDocument.activeOf(charge.id);
                if (doc == null) {
                    continue; // canal assistido puro (BR Code estático) — conciliação é manual (RN-039)
                }
                PspConnection conn = PspConnection.activeOf(charge.tenantId);
                if (conn == null) {
                    continue;
                }
                PixProvider provider = providers.stream()
                        .filter(p -> p.providerId().equals(conn.provider)).findFirst().orElse(null);
                if (provider == null) {
                    continue;
                }
                checked++;
                var status = provider.fetchDocStatus(credentials.decrypt(conn), doc.txid);
                if (status == PixProvider.DocStatus.SETTLED) {
                    // Pago "por fora" do webhook: aplica sem e2eid (evento marca a origem)
                    boolean applied = ingest.apply(PaymentIngestService.PixReceived
                            .fromReconciliation(conn.provider, doc.txid, doc.amount));
                    if (applied) {
                        settled++;
                    }
                }
            }
            run.finish(true, "{\"checked\":" + checked + ",\"settled\":" + settled + "}");
        } catch (Exception e) {
            LOG.error("reconciliation falhou", e);
            run.finish(false, "{\"error\":\"" + e.getClass().getSimpleName() + "\"}");
            throw e;
        }
        return run;
    }
}
