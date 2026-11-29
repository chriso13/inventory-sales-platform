package com.isp.sales;

import com.isp.sales.service.SaleCalculator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class SaleCalculatorTest {

    @Test
    void lineTotalMultipliesAndRounds() {
        assertThat(SaleCalculator.lineTotal(new BigDecimal("19.99"), 3)).isEqualByComparingTo("59.97");
    }

    @Test
    void noTaxNoDiscount() {
        var t = SaleCalculator.totals(new BigDecimal("100.00"), null, BigDecimal.ZERO);
        assertThat(t.total()).isEqualByComparingTo("100.00");
        assertThat(t.tax()).isEqualByComparingTo("0.00");
    }

    @Test
    void taxIsAppliedAfterDiscount() {
        var t = SaleCalculator.totals(new BigDecimal("100.00"), new BigDecimal("20.00"), new BigDecimal("0.10"));
        assertThat(t.tax()).isEqualByComparingTo("8.00");           // (100 - 20) x 10%
        assertThat(t.total()).isEqualByComparingTo("88.00");
    }

    @Test
    void taxRoundsHalfUp() {
        var t = SaleCalculator.totals(new BigDecimal("10.05"), BigDecimal.ZERO, new BigDecimal("0.0825"));
        assertThat(t.tax()).isEqualByComparingTo("0.83");           // 0.829125 -> 0.83
        assertThat(t.total()).isEqualByComparingTo("10.88");
    }

    @Test
    void refundIsTheShareOfWhatWasPaid() {
        // subtotal 100, 20 discount, 10% tax => total 88; returning 25 of goods refunds 25 x 88/100
        BigDecimal refund = SaleCalculator.refundAmount(new BigDecimal("100.00"), new BigDecimal("88.00"),
                new BigDecimal("25.00"), BigDecimal.ZERO, false);
        assertThat(refund).isEqualByComparingTo("22.00");
    }

    @Test
    void returningEverythingRefundsExactlyWhatIsLeft() {
        // three partial refunds that rounded down by a cent each must not leave money behind
        BigDecimal refund = SaleCalculator.refundAmount(new BigDecimal("30.00"), new BigDecimal("32.50"),
                new BigDecimal("10.00"), new BigDecimal("21.66"), true);
        assertThat(refund).isEqualByComparingTo("10.84");
    }

    @Test
    void refundCanNeverExceedTheRemainingBalance() {
        BigDecimal refund = SaleCalculator.refundAmount(new BigDecimal("100.00"), new BigDecimal("100.00"),
                new BigDecimal("80.00"), new BigDecimal("50.00"), false);
        assertThat(refund).isEqualByComparingTo("50.00");
    }
}
