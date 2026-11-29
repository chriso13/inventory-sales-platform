package com.isp.credit.domain;

import com.isp.credit.domain.CreditMath.Allocation;
import com.isp.credit.domain.CreditMath.Open;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The money rules of the credit module (requirements 12.3 and 12.4), without a database. */
class CreditMathTest {

    private static BigDecimal d(String v) { return new BigDecimal(v); }

    @Test
    void example1_purchaseLeavesTheRestAvailableAndAHigherPurchaseIsRejected() {
        BigDecimal limit = d("200.00");
        BigDecimal outstanding = d("130.00");
        assertThat(CreditMath.available(limit, outstanding)).isEqualByComparingTo("70.00");
        assertThat(CreditMath.canPurchase(limit, d("0.00"), d("130.00"))).isTrue();
        assertThat(CreditMath.canPurchase(limit, outstanding, d("70.00"))).isTrue();
        assertThat(CreditMath.canPurchase(limit, outstanding, d("100.00"))).isFalse();
        assertThat(CreditMath.canPurchase(limit, outstanding, d("70.01"))).isFalse();
    }

    @Test
    void example2_partialPaymentRestoresThatAmount() {
        BigDecimal limit = d("300.00");
        assertThat(CreditMath.available(limit, d("300.00"))).isEqualByComparingTo("0.00");
        BigDecimal after = d("300.00").subtract(d("140.00"));
        assertThat(after).isEqualByComparingTo("160.00");
        assertThat(CreditMath.available(limit, after)).isEqualByComparingTo("140.00");
    }

    @Test
    void example3_payingEverythingRestoresTheWholeLimit() {
        assertThat(CreditMath.available(d("300.00"), d("0.00"))).isEqualByComparingTo("300.00");
    }

    @Test
    void installmentsFollowTheTableOfTheRequirements() {
        BigDecimal debt = d("300.00");
        String[] pay = {"50.00", "40.00", "60.00", "100.00", "50.00"};
        String[] left = {"250.00", "210.00", "150.00", "50.00", "0.00"};
        for (int i = 0; i < pay.length; i++) {
            debt = debt.subtract(d(pay[i]));
            assertThat(debt).isEqualByComparingTo(left[i]);
        }
    }

    @Test
    void alertLevelsRiseAt80And100Percent() {
        assertThat(CreditMath.alertLevel(d("100.00"), d("79.99"))).isZero();
        assertThat(CreditMath.alertLevel(d("100.00"), d("80.00"))).isEqualTo(80);
        assertThat(CreditMath.alertLevel(d("100.00"), d("99.99"))).isEqualTo(80);
        assertThat(CreditMath.alertLevel(d("100.00"), d("100.00"))).isEqualTo(100);
        assertThat(CreditMath.alertLevel(d("0.00"), d("0.00"))).isZero();
    }

    @Test
    void utilizationIsAPercentOfTheLimit() {
        assertThat(CreditMath.utilizationPercent(d("200.00"), d("130.00"))).isEqualByComparingTo("65.00");
        assertThat(CreditMath.utilizationPercent(d("0.00"), d("0.00"))).isEqualByComparingTo("0.00");
    }

    @Test
    void repaymentIsAllocatedToTheOldestPurchaseFirst() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        List<Allocation> parts = CreditMath.allocate(
                List.of(new Open(a, d("50.00")), new Open(b, d("80.00")), new Open(c, d("30.00"))), d("100.00"));
        assertThat(parts).hasSize(2);
        assertThat(parts.get(0).purchaseId()).isEqualTo(a);
        assertThat(parts.get(0).amount()).isEqualByComparingTo("50.00");
        assertThat(parts.get(0).remainingAfter()).isEqualByComparingTo("0.00");
        assertThat(parts.get(1).purchaseId()).isEqualTo(b);
        assertThat(parts.get(1).amount()).isEqualByComparingTo("50.00");
        assertThat(parts.get(1).remainingAfter()).isEqualByComparingTo("30.00");
    }
}
