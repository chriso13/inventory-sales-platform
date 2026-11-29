package com.isp.reporting.service;

import com.isp.messaging.events.Contracts.PaymentStatusChanged;
import com.isp.messaging.events.Contracts.SaleCompleted;
import com.isp.messaging.events.Contracts.SaleCompletedLine;
import com.isp.messaging.events.Contracts.SaleReturned;
import com.isp.reporting.repo.FactsStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Facts and figures on real PostgreSQL: idempotent events, business-day boundaries, returns and profit. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({FactsStore.class, ReportDataService.class})
class ReportDataIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    static final ZoneId NY = ZoneId.of("America/New_York");   // UTC-4 on 10 March 2026 (DST began on the 8th)
    static final LocalDate DAY = LocalDate.of(2026, 3, 10);
    static final UUID PRODUCT = UUID.randomUUID();

    @Autowired FactsStore facts;
    @Autowired ReportDataService data;

    private SaleCompleted sale(String number, Instant at, String subtotal, String discount, String tax, String total,
                               int qty, String price, String cost) {
        return new SaleCompleted(UUID.randomUUID(), number, null, new BigDecimal(subtotal), new BigDecimal(discount),
                new BigDecimal(tax), new BigDecimal(total), "cashier", at,
                List.of(new SaleCompletedLine(PRODUCT, "A-1", "Widget", qty, new BigDecimal(price), new BigDecimal(cost))));
    }

    @Test
    void figuresRespectReturnsDaysAndDuplicates() {
        // 23:30 on the 10th in New York (03:30 UTC on the 11th): belongs to the 10th
        SaleCompleted inside = sale("S-1", Instant.parse("2026-03-11T03:30:00Z"), "100.00", "10.00", "7.20", "97.20",
                2, "50.00", "30.00");
        // 00:30 on the 11th in New York: belongs to the 11th, not to the 10th
        SaleCompleted next = sale("S-2", Instant.parse("2026-03-11T04:30:00Z"), "50.00", "0.00", "3.50", "53.50",
                1, "50.00", "30.00");
        facts.recordSale(inside);
        facts.recordSale(inside);              // redelivered event: ignored
        facts.recordSale(next);
        facts.recordReturn(new SaleReturned(inside.saleId(), "S-1", UUID.randomUUID(), new BigDecimal("48.60"),
                new BigDecimal("45.00"), Instant.parse("2026-03-10T15:00:00Z"), List.of(
                new SaleCompletedLine(PRODUCT, "A-1", "Widget", 1, new BigDecimal("50.00"), new BigDecimal("30.00")))));
        UUID paymentId = UUID.randomUUID();
        var payment = new PaymentStatusChanged(paymentId, inside.saleId(), "CASH", "SUCCEEDED", new BigDecimal("97.20"),
                Instant.parse("2026-03-10T14:00:00Z"));
        facts.recordPayment(payment);
        facts.recordPayment(payment);

        ReportData d = data.build(DAY, DAY, NY, null);

        var s = d.summary();
        assertThat(s.orders()).isEqualTo(1);
        assertThat(s.grossSales()).isEqualByComparingTo("100.00");
        assertThat(s.discounts()).isEqualByComparingTo("10.00");
        assertThat(s.returnedRevenue()).isEqualByComparingTo("45.00");
        assertThat(s.netSales()).isEqualByComparingTo("45.00");          // 100 - 10 - 45
        assertThat(s.cogs()).isEqualByComparingTo("30.00");              // 60 sold - 30 returned
        assertThat(s.grossProfit()).isEqualByComparingTo("15.00");
        assertThat(s.marginPct()).isEqualByComparingTo("33.3");
        assertThat(s.totalCollected()).isEqualByComparingTo("97.20");
        assertThat(s.refunds()).isEqualByComparingTo("48.60");

        assertThat(d.trend()).hasSize(1);
        assertThat(d.trend().get(0).label()).isEqualTo("2026-03-10");
        assertThat(d.trend().get(0).orders()).isEqualTo(1);

        var product = d.topProducts().get(0);
        assertThat(product.units()).isEqualTo(1);                        // 2 sold - 1 returned
        assertThat(product.revenue()).isEqualByComparingTo("50.00");
        assertThat(product.profit()).isEqualByComparingTo("20.00");

        assertThat(d.payments()).extracting("method").containsExactly("CASH", "CHECK", "CREDIT_CARD", "DEBIT_CARD");
        assertThat(d.payments().get(0).amount()).isEqualByComparingTo("97.20");
        assertThat(d.payments().get(0).count()).isEqualTo(1);

        // the previous period (the 9th) is empty
        assertThat(d.previous().orders()).isZero();

        // both days together include the late sale
        assertThat(data.build(DAY, DAY.plusDays(1), NY, null).summary().orders()).isEqualTo(2);
    }

    @Test
    void emptyPeriodGivesZerosNotErrors() {
        ReportData d = data.build(LocalDate.of(2020, 1, 1), LocalDate.of(2020, 1, 7), NY, null);
        assertThat(d.summary().orders()).isZero();
        assertThat(d.summary().marginPct()).isEqualByComparingTo("0");
        assertThat(d.trend()).hasSize(7);
        assertThat(d.topProducts()).isEmpty();
    }

    @Test
    void figuresCanBeLimitedToOneBranch() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        LocalDate day = LocalDate.of(2026, 5, 4);
        Instant at = Instant.parse("2026-05-04T16:00:00Z");
        SaleCompleted sa = branchSale(a, "A-1", at, "100.00", "70.00", "SKU-A");
        SaleCompleted sb = branchSale(b, "B-1", at, "40.00", "20.00", "SKU-B");
        facts.recordSale(sa);
        facts.recordSale(sb);
        facts.recordPayment(new PaymentStatusChanged(UUID.randomUUID(), sa.saleId(), "CASH", "SUCCEEDED",
                new BigDecimal("100.00"), at, a));
        facts.recordPayment(new PaymentStatusChanged(UUID.randomUUID(), sb.saleId(), "CHECK", "SUCCEEDED",
                new BigDecimal("40.00"), at, b));
        facts.recordReturn(new SaleReturned(sb.saleId(), "B-1", UUID.randomUUID(), new BigDecimal("40.00"),
                new BigDecimal("40.00"), at, List.of(new SaleCompletedLine(PRODUCT, "SKU-B", "Widget", 1,
                new BigDecimal("40.00"), new BigDecimal("20.00"))), b));

        ReportData onlyA = data.build(day, day, NY, null, a);
        assertThat(onlyA.summary().orders()).isEqualTo(1);
        assertThat(onlyA.summary().netSales()).isEqualByComparingTo("100.00");
        assertThat(onlyA.topProducts()).extracting("sku").containsExactly("SKU-A");
        assertThat(onlyA.payments().get(0).amount()).isEqualByComparingTo("100.00");     // CASH
        assertThat(onlyA.trend().get(0).orders()).isEqualTo(1);

        ReportData onlyB = data.build(day, day, NY, null, b);
        assertThat(onlyB.summary().returnedRevenue()).isEqualByComparingTo("40.00");      // B's own return
        assertThat(onlyB.summary().netSales()).isEqualByComparingTo("0.00");
        assertThat(onlyB.topProducts()).extracting("sku").containsExactly("SKU-B");

        // no filter = every branch (the same currency)
        assertThat(data.build(day, day, NY, null).summary().orders()).isEqualTo(2);
        // a branch with nothing gets zeros, not another branch's figures
        assertThat(data.build(day, day, NY, null, UUID.randomUUID()).summary().orders()).isZero();
    }

    @Test
    void eventsWithoutABranchBelongToTheMainBranch() {
        LocalDate day = LocalDate.of(2026, 6, 9);
        facts.recordSale(sale("OLD-1", Instant.parse("2026-06-09T16:00:00Z"), "10.00", "0.00", "0.00", "10.00", 1,
                "10.00", "5.00"));
        UUID main = com.isp.common.contract.BootstrapIds.MAIN_BRANCH_ID;
        assertThat(data.build(day, day, NY, null, main).summary().orders()).isEqualTo(1);
    }

    private SaleCompleted branchSale(UUID branch, String number, Instant at, String price, String cost, String sku) {
        return new SaleCompleted(UUID.randomUUID(), number, null, new BigDecimal(price), BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2), new BigDecimal(price), "cashier", at,
                List.of(new SaleCompletedLine(PRODUCT, sku, "Widget", 1, new BigDecimal(price), new BigDecimal(cost))),
                branch);
    }
}
