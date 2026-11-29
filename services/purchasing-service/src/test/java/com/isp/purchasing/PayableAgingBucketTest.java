package com.isp.purchasing;

import com.isp.purchasing.domain.BillStatus;
import com.isp.purchasing.domain.SupplierBill;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Pure rules of a bill (no database). */
class PayableAgingBucketTest {

    private SupplierBill bill(String total, String paid, LocalDate due) {
        SupplierBill b = new SupplierBill();
        b.setTotal(new BigDecimal(total));
        b.setAmountPaid(new BigDecimal(paid));
        b.setDueDate(due);
        b.refreshStatus();
        return b;
    }

    @Test
    void statusFollowsTheAmountsAndOverdueOnlyWhenUnpaidAndPastDue() {
        LocalDate today = LocalDate.of(2026, 11, 12);
        assertThat(bill("100", "0", today).getStatus()).isEqualTo(BillStatus.OPEN);
        assertThat(bill("100", "40", today).getStatus()).isEqualTo(BillStatus.PARTIALLY_PAID);
        assertThat(bill("100", "100", today).getStatus()).isEqualTo(BillStatus.PAID);
        assertThat(bill("100", "0", today).overdue(today)).isFalse();                  // due today is not late yet
        assertThat(bill("100", "0", today.minusDays(1)).overdue(today)).isTrue();
        assertThat(bill("100", "100", today.minusDays(9)).overdue(today)).isFalse();   // paid
        assertThat(bill("100", "40", today.minusDays(9)).outstanding()).isEqualByComparingTo("60");
    }

    @Test
    void aVoidBillStaysVoid() {
        SupplierBill b = bill("100", "0", LocalDate.now());
        b.setStatus(BillStatus.VOID);
        b.refreshStatus();
        assertThat(b.getStatus()).isEqualTo(BillStatus.VOID);
    }
}
