package br.com.cobrazap.billingengine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Regras de dinheiro em um único lugar (doc 04 §4): multa (RN-012), juros de mora
 * pro rata die (RN-012) e desconto pontualidade (RN-013). Arredondamento HALF_EVEN.
 */
public final class MoneyCalc {

    public static final BigDecimal MAX_FINE_PCT = new BigDecimal("2.00");
    public static final BigDecimal MAX_INTEREST_PCT_MONTH = new BigDecimal("1.00");

    private MoneyCalc() {
    }

    /** Multa fixa sobre o principal ao atrasar (limitada a 2% por lei — RN-012). */
    public static BigDecimal fine(BigDecimal principal, BigDecimal finePct) {
        if (finePct == null || principal.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal pct = finePct.min(MAX_FINE_PCT);
        return principal.multiply(pct)
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_EVEN);
    }

    /** Juros de mora pro rata die: (pct_mês/30) × dias de atraso, limitado a 1% a.m. (RN-012). */
    public static BigDecimal interest(BigDecimal principal, BigDecimal interestPctMonth,
                                      LocalDate dueDate, LocalDate today) {
        if (interestPctMonth == null || principal.signum() <= 0 || !today.isAfter(dueDate)) {
            return BigDecimal.ZERO.setScale(2);
        }
        long daysLate = ChronoUnit.DAYS.between(dueDate, today);
        BigDecimal pct = interestPctMonth.min(MAX_INTEREST_PCT_MONTH);
        return principal.multiply(pct)
                .multiply(BigDecimal.valueOf(daysLate))
                .divide(new BigDecimal("3000"), 2, RoundingMode.HALF_EVEN); // pct/100 ÷ 30 dias
    }

    /** RN-013: valor com desconto até D0; depois, valor cheio. */
    public static BigDecimal punctualValue(BigDecimal principal, BigDecimal discount,
                                           LocalDate dueDate, LocalDate today) {
        if (discount == null || discount.signum() <= 0 || today.isAfter(dueDate)) {
            return principal;
        }
        BigDecimal result = principal.subtract(discount);
        return result.signum() > 0 ? result : principal; // desconto nunca zera/negativa a cobrança
    }

    /** Total devido hoje: principal + multa + juros (se em atraso) ou valor pontual (até D0). */
    public static BigDecimal totalDue(BigDecimal principal, BigDecimal finePct,
                                      BigDecimal interestPctMonth, BigDecimal punctualityDiscount,
                                      LocalDate dueDate, LocalDate today) {
        if (today.isAfter(dueDate)) {
            return principal
                    .add(fine(principal, finePct))
                    .add(interest(principal, interestPctMonth, dueDate, today))
                    .setScale(2, RoundingMode.HALF_EVEN);
        }
        return punctualValue(principal, punctualityDiscount, dueDate, today)
                .setScale(2, RoundingMode.HALF_EVEN);
    }
}
