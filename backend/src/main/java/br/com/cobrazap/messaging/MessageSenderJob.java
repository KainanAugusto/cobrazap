package br.com.cobrazap.messaging;

import br.com.cobrazap.billingengine.Charge;
import br.com.cobrazap.billingengine.ChargeEvent;
import br.com.cobrazap.billingengine.ChargePricing;
import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.dunning.SendWindow;
import br.com.cobrazap.shared.JobRun;
import br.com.cobrazap.tenancy.Tenant;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.value.SetArgs;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Envio automático da régua (RN-031/032/036) para tenants no canal `automatic` com Cloud API
 * conectada. Respeita a janela de envio (desliza fora dela), pula opt-out (RN-033), agrega
 * cobranças por pagador/dia e — reconferindo antes de enviar — nunca cobra uma cobrança já paga
 * (RN-031). Recibos (template `receipt`) saem mesmo com a cobrança liquidada. Registra entrega e
 * custo em `message_log`/`usage_counter` (RN-051).
 */
@ApplicationScoped
public class MessageSenderJob {

    private static final Logger LOG = Logger.getLogger(MessageSenderJob.class);
    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    /** Custo estimado por mensagem utility no Brasil (doc 07 §2.4) — base de fair use/excedente. */
    static final BigDecimal COST_PER_MSG = new BigDecimal("0.06");

    @Inject
    RedisDataSource redis;

    @Inject
    SendWindow window;

    @Inject
    WhatsappCredentialsCodec codec;

    @Inject
    WhatsappSender sender;

    @Inject
    PixResolver pixResolver;

    @Inject
    ChargePricing pricing;

    /** A cada 30 min entre 8h e 20h UTC; a janela por tenant (RN-032) refina dentro do runAll. */
    @Scheduled(cron = "0 0,30 8-20 * * ?")
    void scheduled() {
        String held = redis.value(String.class).setGet("job:message-sender:lease", "1",
                new SetArgs().nx().px(10 * 60 * 1000));
        if (held != null) {
            return;
        }
        runAll(Instant.now());
    }

    @Transactional
    public JobRun runAll(Instant now) {
        JobRun run = JobRun.start("message-sender");
        int sent = 0;
        int skippedPaid = 0;
        int skippedOptOut = 0;
        int failed = 0;
        try {
            for (Tenant tenant : Tenant.<Tenant>list(
                    "sendChannel = 'automatic' and status in ('trial','active','past_due')")) {
                WhatsappConnection conn = WhatsappConnection.connectedOf(tenant.id);
                if (conn == null) {
                    continue; // canal automático sem conexão ativa: nada a enviar
                }
                ZoneId zone = ZoneId.of(tenant.timezone);
                if (!window.isOpen(now.atZone(zone))) {
                    continue; // fora da janela (RN-032): tarefas seguem 'scheduled' p/ a próxima abertura
                }
                LocalDate today = LocalDate.now(zone);
                WhatsappSender.WhatsappCredentials creds = codec.decrypt(conn);

                List<MessageOutbox> due = MessageOutbox.list(
                        "tenantId = ?1 and status = 'scheduled' and scheduledFor <= ?2 "
                                + "order by payerId, scheduledFor", tenant.id, now);
                Map<UUID, List<MessageOutbox>> byPayer = new LinkedHashMap<>();
                for (MessageOutbox task : due) {
                    byPayer.computeIfAbsent(task.payerId, k -> new ArrayList<>()).add(task);
                }

                for (var entry : byPayer.entrySet()) {
                    Payer payer = Payer.findById(entry.getKey());
                    List<MessageOutbox> tasks = entry.getValue();
                    if (payer == null || payer.deletedAt != null) {
                        tasks.forEach(t -> t.status = "canceled");
                        continue;
                    }
                    if (payer.waOptOut) {
                        tasks.forEach(t -> t.status = "skipped_optout"); // RN-033
                        skippedOptOut += tasks.size();
                        continue;
                    }

                    // RN-031: reconfere o pagamento imediatamente antes de enviar. Cobrança já paga
                    // não gera passo (recibo é a exceção — sai justamente por causa do pagamento).
                    List<MessageOutbox> dunning = new ArrayList<>();
                    List<MessageOutbox> receipts = new ArrayList<>();
                    for (MessageOutbox task : tasks) {
                        boolean receipt = "receipt".equals(task.templateKey);
                        Charge charge = task.chargeId == null ? null : Charge.findById(task.chargeId);
                        if (receipt) {
                            receipts.add(task);
                        } else if (charge != null && charge.isOpen()) {
                            dunning.add(task);
                        } else {
                            task.status = "skipped_paid";
                            skippedPaid++;
                        }
                    }

                    // Recibos saem individualmente (não são cobrança); régua agrega 1 msg/pagador/dia
                    for (MessageOutbox receipt : receipts) {
                        boolean ok = dispatch(tenant, payer, creds, receipt, List.of(receipt), today);
                        sent += ok ? 1 : 0;
                        failed += ok ? 0 : 1;
                    }
                    if (!dunning.isEmpty()) {
                        MessageOutbox anchor = mostUrgent(dunning); // cobrança mais atrasada
                        boolean ok = dispatch(tenant, payer, creds, anchor, dunning, today);
                        sent += ok ? 1 : 0;
                        failed += ok ? 0 : 1;
                    }
                }
            }
            run.finish(true, "{\"sent\":" + sent + ",\"skipped_paid\":" + skippedPaid
                    + ",\"skipped_optout\":" + skippedOptOut + ",\"failed\":" + failed + "}");
        } catch (Exception e) {
            LOG.error("message-sender falhou", e);
            run.finish(false, "{\"error\":\"" + e.getClass().getSimpleName() + "\"}");
            throw e;
        }
        return run;
    }

    /**
     * Envia UMA mensagem (template do {@code anchor}) e marca todas as {@code toMark} como enviadas
     * (agregação por pagador — RN-032). Falha marca só o anchor como `failed`.
     */
    private boolean dispatch(Tenant tenant, Payer payer, WhatsappSender.WhatsappCredentials creds,
                             MessageOutbox anchor, List<MessageOutbox> toMark, LocalDate today) {
        try {
            List<String> params = params(tenant, payer, anchor, today);
            WhatsappSender.SendResult result =
                    sender.sendTemplate(creds, payer.phoneE164, anchor.templateKey, params);

            Instant nowTs = Instant.now();
            for (MessageOutbox task : toMark) {
                task.status = "sent";
                task.sentAt = nowTs;
            }
            MessageLog log = new MessageLog();
            log.id = UUID.randomUUID();
            log.tenantId = tenant.id;
            log.payerId = payer.id;
            log.chargeId = anchor.chargeId;
            log.channel = "whatsapp";
            log.delivery = "queued"; // vira sent/delivered/read via webhook Meta (RN-036)
            log.templateKey = anchor.templateKey;
            log.waMessageId = result.waMessageId();
            log.bodyPreview = String.join(" · ", params);
            log.costEstimate = COST_PER_MSG;
            log.persist();
            incrementMsgUsage(tenant.id, today);
            Charge charge = anchor.chargeId == null ? null : Charge.findById(anchor.chargeId);
            if (charge != null) {
                ChargeEvent.record(charge, "dunning_sent:auto:" + anchor.templateKey, "system");
            }
            return true;
        } catch (Exception e) {
            LOG.warnf("envio automático falhou (payer=%s, template=%s): %s",
                    payer.id, anchor.templateKey, e.getMessage());
            anchor.status = "failed";
            anchor.failReason = e.getMessage();
            MessageLog log = new MessageLog();
            log.id = UUID.randomUUID();
            log.tenantId = tenant.id;
            log.payerId = payer.id;
            log.chargeId = anchor.chargeId;
            log.channel = "whatsapp";
            log.delivery = "failed";
            log.templateKey = anchor.templateKey;
            log.persist();
            return false;
        }
    }

    /** Parâmetros posicionais do template (doc 07 §2.3). */
    private List<String> params(Tenant tenant, Payer payer, MessageOutbox task, LocalDate today) {
        Charge charge = task.chargeId == null ? null : Charge.findById(task.chargeId);
        if ("receipt".equals(task.templateKey) && charge != null) {
            String value = "R$ " + charge.paidAmount.toPlainString().replace(".", ",");
            String date = charge.paidAt == null ? today.format(BR_DATE)
                    : charge.paidAt.atZone(ZoneId.of(tenant.timezone)).toLocalDate().format(BR_DATE);
            return List.of(value, date, tenant.name);
        }
        BigDecimal total = pricing.currentTotal(charge, today);
        String pix = pixResolver.copyPaste(tenant, charge, total, payer);
        return List.of(firstName(payer.name),
                "R$ " + total.toPlainString().replace(".", ","), pix);
    }

    /** Cobrança mais atrasada (vencimento mais antigo) — a mais urgente para a agregação. */
    private static MessageOutbox mostUrgent(List<MessageOutbox> dunning) {
        MessageOutbox best = dunning.get(0);
        LocalDate bestDue = dueOf(best);
        for (MessageOutbox task : dunning) {
            LocalDate due = dueOf(task);
            if (due != null && (bestDue == null || due.isBefore(bestDue))) {
                best = task;
                bestDue = due;
            }
        }
        return best;
    }

    private static LocalDate dueOf(MessageOutbox task) {
        Charge charge = task.chargeId == null ? null : Charge.findById(task.chargeId);
        return charge == null ? null : charge.dueDate;
    }

    private void incrementMsgUsage(UUID tenantId, LocalDate today) {
        MessageOutbox.getEntityManager()
                .createNativeQuery("insert into usage_counter (tenant_id, month, msgs_sent, msg_cost_brl) "
                        + "values (:t, :m, 1, :c) on conflict (tenant_id, month) do update "
                        + "set msgs_sent = usage_counter.msgs_sent + 1, "
                        + "msg_cost_brl = usage_counter.msg_cost_brl + :c")
                .setParameter("t", tenantId)
                .setParameter("m", today.withDayOfMonth(1))
                .setParameter("c", COST_PER_MSG)
                .executeUpdate();
    }

    static String firstName(String full) {
        int space = full.indexOf(' ');
        return space > 0 ? full.substring(0, space) : full;
    }
}
