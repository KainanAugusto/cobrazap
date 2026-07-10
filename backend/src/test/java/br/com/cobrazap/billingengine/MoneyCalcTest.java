package br.com.cobrazap.billingengine;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.BigRange;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regras de dinheiro (RN-012/013) — property-based conforme doc 09 §4. */
class MoneyCalcTest {

    static final LocalDate DUE = LocalDate.of(2026, 7, 10);

    // ---- Exemplos determinísticos (memória de cálculo conferível) ----

    @Test
    void fineIsTwoPercentCapped() {
        // R$ 100 × 2% = R$ 2,00; pedido de 5% é limitado aos 2% legais (RN-012)
        assertEquals(new BigDecimal("2.00"),
                MoneyCalc.fine(new BigDecimal("100.00"), new BigDecimal("2.00")));
        assertEquals(new BigDecimal("2.00"),
                MoneyCalc.fine(new BigDecimal("100.00"), new BigDecimal("5.00")));
    }

    @Test
    void interestIsProRataDie() {
        // R$ 300, 1% a.m., 15 dias: 300 × 0,01 × 15/30 = R$ 1,50 (RN-012)
        assertEquals(new BigDecimal("1.50"),
                MoneyCalc.interest(new BigDecimal("300.00"), new BigDecimal("1.00"),
                        DUE, DUE.plusDays(15)));
    }

    @Test
    void punctualityDiscountOnlyUntilDueDate() {
        BigDecimal principal = new BigDecimal("99.00");
        BigDecimal discount = new BigDecimal("10.00");
        assertEquals(new BigDecimal("89.00"),
                MoneyCalc.punctualValue(principal, discount, DUE, DUE)); // até D0 (RN-013)
        assertEquals(principal,
                MoneyCalc.punctualValue(principal, discount, DUE, DUE.plusDays(1)));
    }

    @Test
    void totalDueOnLateChargeAddsFineAndInterest() {
        // R$ 119,90 + 2% (R$ 2,40) + 1% a.m. × 10d (R$ 0,40) = R$ 122,70
        BigDecimal total = MoneyCalc.totalDue(new BigDecimal("119.90"), new BigDecimal("2.00"),
                new BigDecimal("1.00"), null, DUE, DUE.plusDays(10));
        assertEquals(new BigDecimal("122.70"), total);
    }

    // ---- Propriedades ----

    @Property
    void totalNeverBelowPrincipalWhenLate(
            @ForAll @BigRange(min = "0.01", max = "99999.99") BigDecimal principal,
            @ForAll @BigRange(min = "0.00", max = "2.00") BigDecimal finePct,
            @ForAll @BigRange(min = "0.00", max = "1.00") BigDecimal interestPct,
            @ForAll @IntRange(min = 1, max = 365) int daysLate) {
        BigDecimal p = principal.setScale(2, java.math.RoundingMode.HALF_EVEN);
        BigDecimal total = MoneyCalc.totalDue(p, finePct, interestPct, null, DUE, DUE.plusDays(daysLate));
        assertTrue(total.compareTo(p) >= 0, "atraso nunca reduz o devido");
        assertEquals(2, total.scale());
    }

    @Property
    void interestGrowsMonotonicallyWithDays(
            @ForAll @BigRange(min = "1.00", max = "9999.99") BigDecimal principal,
            @ForAll @IntRange(min = 1, max = 180) int days) {
        BigDecimal p = principal.setScale(2, java.math.RoundingMode.HALF_EVEN);
        BigDecimal d1 = MoneyCalc.interest(p, BigDecimal.ONE, DUE, DUE.plusDays(days));
        BigDecimal d2 = MoneyCalc.interest(p, BigDecimal.ONE, DUE, DUE.plusDays(days + 30));
        assertTrue(d2.compareTo(d1) >= 0);
    }

    @Property
    void discountNeverZeroesTheCharge(
            @ForAll @BigRange(min = "0.01", max = "999.99") BigDecimal principal,
            @ForAll @BigRange(min = "0.01", max = "1999.99") BigDecimal discount) {
        BigDecimal p = principal.setScale(2, java.math.RoundingMode.HALF_EVEN);
        BigDecimal result = MoneyCalc.punctualValue(p, discount, DUE, DUE);
        assertTrue(result.signum() > 0, "desconto nunca zera/negativa (RN-013)");
    }
}
