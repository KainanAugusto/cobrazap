package br.com.cobrazap.dunning;

import br.com.cobrazap.billingengine.Charge;
import br.com.cobrazap.billingengine.ChargeEvent;
import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.messaging.MessageOutbox;
import br.com.cobrazap.messaging.PayerReply;
import br.com.cobrazap.messaging.WhatsappConnection;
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
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Materializa os passos da régua (RN-030) como tarefas na outbox.
 * Canal assistido (RN-037): status `awaiting_manual` → lista do dia.
 * Passo cujo dia é HOJE (timezone do tenant) vira tarefa; opt-out é pulado (RN-033);
 * cobrança paga não gera passo (RN-031).
 */
@ApplicationScoped
public class DunningMaterializer {

    private static final Logger LOG = Logger.getLogger(DunningMaterializer.class);

    @Inject
    RedisDataSource redis;

    /** 08:10 UTC, logo após a geração. */
    @Scheduled(cron = "0 10 8 * * ?")
    void scheduled() {
        var values = redis.value(String.class);
        String held = values.setGet("job:dunning-scheduler:lease", "1",
                new SetArgs().nx().px(10 * 60 * 1000));
        if (held != null) {
            LOG.info("dunning-scheduler: lease em uso, pulando execução");
            return;
        }
        runAll();
    }

    @Transactional
    public JobRun runAll() {
        JobRun run = JobRun.start("dunning-scheduler");
        int materialized = 0;
        int skippedOptOut = 0;
        try {
            // 'free' incluso: a régua assistida é o núcleo do piso Grátis (RN-054/037)
            for (Tenant tenant : Tenant.<Tenant>list("status in ('trial','free','active','past_due')")) {
                ZoneId zone = ZoneId.of(tenant.timezone);
                LocalDate today = LocalDate.now(zone);
                DunningPolicy policy = DunningPolicy.defaultOf(tenant.id);
                if (policy == null) {
                    continue;
                }
                // RN-037: canal automático (Cloud API conectada) → passo nasce 'scheduled' p/ o sender;
                // caso contrário 'awaiting_manual' (lista do dia). Piso/free nunca é automático.
                boolean automatic = "automatic".equals(tenant.sendChannel)
                        && WhatsappConnection.connectedOf(tenant.id) != null;
                String initialStatus = automatic ? "scheduled" : "awaiting_manual";
                for (DunningStep step : DunningStep.enabledOf(policy.id)) {
                    // Cobranças cujo passo cai hoje: due_date = hoje - offset
                    LocalDate dueDateForStep = today.minusDays(step.offsetDays);
                    for (Charge charge : Charge.<Charge>list(
                            "tenantId = ?1 and dueDate = ?2 and status in ('scheduled','issued','overdue')",
                            tenant.id, dueDateForStep)) {
                        if (MessageOutbox.count("chargeId = ?1 and templateKey = ?2",
                                charge.id, step.templateKey) > 0) {
                            continue; // idempotente por cobrança+passo
                        }
                        Payer payer = Payer.findById(charge.payerId);
                        if (payer == null || payer.deletedAt != null) {
                            continue;
                        }
                        if (payer.waOptOut) {
                            // TODO(v1.1-email-fallback): RN-033 — com e-mail cadastrado, migrar o
                            //  passo para EmailSender e alertar o tenant no painel (doc 07 §3).
                            skippedOptOut++; // RN-033
                            continue;
                        }
                        // RN-035: promessa de pagamento em aberto silencia a régua daquele pagador
                        if (PayerReply.hasActivePromise(tenant.id, payer.id, today)) {
                            continue;
                        }
                        MessageOutbox task = new MessageOutbox();
                        task.id = UUID.randomUUID();
                        task.tenantId = tenant.id;
                        task.payerId = charge.payerId;
                        task.chargeId = charge.id;
                        task.templateKey = step.templateKey;
                        task.scheduledFor = today.atTime(LocalTime.of(8, 30)).atZone(zone).toInstant();
                        task.status = initialStatus; // RN-037: 'scheduled' (automático) ou 'awaiting_manual'
                        task.persist();
                        materialized++;

                        if (charge.status.equals("scheduled")) {
                            charge.status = "issued"; // entrou na régua (RN-014)
                            ChargeEvent.record(charge, "issued", "system");
                        }
                        ChargeEvent.record(charge, "dunning_step_materialized:" + step.templateKey, "system");
                    }
                }
            }
            run.finish(true, "{\"materialized\":" + materialized
                    + ",\"skipped_optout\":" + skippedOptOut + "}");
        } catch (Exception e) {
            LOG.error("dunning-scheduler falhou", e);
            run.finish(false, "{\"error\":\"" + e.getClass().getSimpleName() + "\"}");
            throw e;
        }
        return run;
    }

    /** Instante do passo no fuso do tenant (aqui para testes de janela futuros). */
    static Instant stepInstant(LocalDate day, ZoneId zone) {
        return day.atTime(LocalTime.of(8, 30)).atZone(zone).toInstant();
    }
}
