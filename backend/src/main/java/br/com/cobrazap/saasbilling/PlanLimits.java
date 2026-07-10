package br.com.cobrazap.saasbilling;

import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.shared.ProblemException;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** Limites por plano (RN-050/054). Bloqueia apenas CRIAÇÃO — nunca operação existente. */
@ApplicationScoped
public class PlanLimits {

    public static final int FREE_MAX_ACTIVE_PAYERS = 30;
    public static final int FREE_MAX_CHARGES_PER_MONTH = 50;

    public TenantSubscription subscriptionOf(UUID tenantId) {
        return TenantSubscription.find("tenantId", tenantId).firstResult();
    }

    /** RN-054: plano Grátis → até 30 pagadores ativos. */
    public void checkCanCreatePayer(UUID tenantId) {
        TenantSubscription sub = subscriptionOf(tenantId);
        if (sub != null && "gratis".equals(sub.plan)
                && Payer.countActive(tenantId) >= FREE_MAX_ACTIVE_PAYERS) {
            throw new ProblemException(402, "free-plan-limit", "Limite do plano Grátis",
                    "O plano Grátis permite até " + FREE_MAX_ACTIVE_PAYERS
                            + " pagadores ativos. Faça upgrade para continuar crescendo.");
        }
    }
}
