package br.com.cobrazap.billingengine;

import br.com.cobrazap.catalog.Contract;
import br.com.cobrazap.catalog.Plan;
import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Valor devido HOJE de uma cobrança (RN-012/013): parâmetros de multa/juros vêm do plano do contrato. */
@ApplicationScoped
public class ChargePricing {

    public BigDecimal currentTotal(Charge charge, LocalDate today) {
        BigDecimal principal = charge.baseAmount.add(charge.adjustment);
        BigDecimal finePct = null;
        BigDecimal interestPct = null;
        BigDecimal punctuality = null;
        if (charge.contractId != null) {
            Contract contract = Contract.findById(charge.contractId);
            Plan plan = contract != null ? Plan.findById(contract.planId) : null;
            if (plan != null) {
                finePct = plan.finePct;
                interestPct = plan.interestPctMonth;
                punctuality = plan.punctualityDiscount;
            }
        }
        return MoneyCalc.totalDue(principal, finePct, interestPct, punctuality, charge.dueDate, today);
    }
}
