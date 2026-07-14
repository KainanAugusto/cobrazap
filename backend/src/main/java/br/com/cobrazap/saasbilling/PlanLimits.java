package br.com.cobrazap.saasbilling;

import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.tenancy.Tenant;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Limites por status do tenant (RN-050/052/054) — bloqueiam apenas CRIAÇÃO, nunca operação existente.
 * trial: tudo liberado, até 50 cobranças emitidas no período (RN-052).
 * free (piso pós-trial): 10 pagadores ativos + 50 cobranças/mês (RN-054, doc 10 §2).
 * pagos: franquia RN-050 avisa/cobra excedente — nunca bloqueia (billing entra na Fase 4).
 */
@ApplicationScoped
public class PlanLimits {

    /** Duração do reverse trial (RN-052) — fonte única, usada no cadastro e na contagem do período. */
    public static final int TRIAL_DAYS = 14;
    public static final int TRIAL_MAX_CHARGES = 50;
    public static final int FREE_MAX_ACTIVE_PAYERS = 10;
    public static final int FREE_MAX_CHARGES_PER_MONTH = 50;

    /**
     * Recurso exclusivo de trial/pagos (doc 10 §2: piso tem só o painel "hoje" e dashboard básico).
     * No piso Grátis → 402 `trial-expired` (catálogo doc 06 §8). Nunca bloqueia operação existente —
     * use apenas para features (relatórios, conexões), jamais para cobrança/baixa/lista do dia.
     */
    public static void checkPaidFeature(Tenant tenant, String feature) {
        if (tenant.isFreeFloor()) {
            throw new ProblemException(402, "trial-expired", "Recurso do plano pago",
                    feature + " faz parte do trial e dos planos pagos. Assine para liberar (RN-054).");
        }
    }

    /** RN-054: piso Grátis → até 10 pagadores ativos. Trial e pagos não têm teto de pagadores. */
    public void checkCanCreatePayers(UUID tenantId, int howMany) {
        Tenant tenant = Tenant.findById(tenantId);
        if (tenant == null || !tenant.isFreeFloor()) {
            return;
        }
        if (Payer.countActive(tenantId) + howMany > FREE_MAX_ACTIVE_PAYERS) {
            throw new ProblemException(402, "free-plan-limit", "Limite do piso Grátis",
                    "O piso Grátis permite até " + FREE_MAX_ACTIVE_PAYERS
                            + " pagadores ativos. Assine um plano para continuar crescendo.");
        }
    }

    public void checkCanCreatePayer(UUID tenantId) {
        checkCanCreatePayers(tenantId, 1);
    }

    /** Emissão de cobrança: teto do trial (50 no período) ou do piso (50/mês). Pagos nunca bloqueiam (RN-050). */
    public void checkCanEmitCharge(Tenant tenant, LocalDate today) {
        if (tenant.isTrial() && trialUsage(tenant) >= TRIAL_MAX_CHARGES) {
            throw new ProblemException(402, "quota-exceeded", "Limite do trial",
                    "O trial emite até " + TRIAL_MAX_CHARGES
                            + " cobranças. Assine um plano para continuar emitindo.");
        }
        if (tenant.isFreeFloor() && monthUsage(tenant.id, today) >= FREE_MAX_CHARGES_PER_MONTH) {
            throw new ProblemException(402, "free-plan-limit", "Limite do piso Grátis",
                    "O piso Grátis emite até " + FREE_MAX_CHARGES_PER_MONTH
                            + " cobranças/mês. Assine um plano para continuar emitindo.");
        }
    }

    /** Variante silenciosa para jobs (pula e conta, sem erro). */
    public boolean canEmitCharge(Tenant tenant, LocalDate today) {
        try {
            checkCanEmitCharge(tenant, today);
            return true;
        } catch (ProblemException e) {
            return false;
        }
    }

    /** Cobranças emitidas no mês corrente (usage_counter, RN-050). */
    public long monthUsage(UUID tenantId, LocalDate today) {
        Number count = (Number) TenantSubscription.getEntityManager()
                .createNativeQuery("select coalesce(charges_issued,0) from usage_counter "
                        + "where tenant_id = :tenant and month = :month")
                .setParameter("tenant", tenantId)
                .setParameter("month", today.withDayOfMonth(1))
                .getResultStream().findFirst().orElse(0);
        return count.longValue();
    }

    /**
     * Cobranças emitidas DURANTE o trial (RN-052) — conta linhas de `charge` desde o início do
     * período (`trial_ends_at − TRIAL_DAYS`), não o acumulado histórico: um tenant migrado para
     * trial pela V3 pode ter emissões antigas que não contam para o teto do trial.
     */
    public long trialUsage(Tenant tenant) {
        Instant trialStart = tenant.trialEndsAt != null
                ? tenant.trialEndsAt.minus(TRIAL_DAYS, ChronoUnit.DAYS)
                : tenant.createdAt;
        Number count = (Number) TenantSubscription.getEntityManager()
                .createNativeQuery("select count(*) from charge where tenant_id = :tenant "
                        + "and created_at >= :start")
                .setParameter("tenant", tenant.id)
                .setParameter("start", trialStart)
                .getSingleResult();
        return count.longValue();
    }

    /** Incrementa o contador de emissão do mês (RN-050 — base de franquia e excedente). */
    public void incrementUsage(UUID tenantId, LocalDate today) {
        TenantSubscription.getEntityManager()
                .createNativeQuery("insert into usage_counter (tenant_id, month, charges_issued) "
                        + "values (:tenant, :month, 1) "
                        + "on conflict (tenant_id, month) do update "
                        + "set charges_issued = usage_counter.charges_issued + 1")
                .setParameter("tenant", tenantId)
                .setParameter("month", today.withDayOfMonth(1))
                .executeUpdate();
    }
}
