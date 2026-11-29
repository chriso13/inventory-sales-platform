package com.isp.reporting.service;

import com.isp.reporting.service.ReportConsolidator.Part;
import com.isp.reporting.service.ReportData.InventorySummary;
import com.isp.reporting.service.ReportData.LowStockRow;
import com.isp.reporting.service.ReportData.PaymentRow;
import com.isp.reporting.service.ReportData.ProductRow;
import com.isp.reporting.service.ReportData.Summary;
import com.isp.reporting.service.ReportData.TrendRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The overall report converts each branch with its own rate and only then adds up. */
class ReportConsolidatorTest {

    static final LocalDate D1 = LocalDate.of(2026, 3, 1);
    static final LocalDate D2 = LocalDate.of(2026, 3, 2);

    private static BigDecimal m(String v) {
        return new BigDecimal(v);
    }

    private static Summary summary(long orders, String gross, String net, String cogs, String collected) {
        BigDecimal profit = m(net).subtract(m(cogs));
        return new Summary(orders, m(gross), m("0"), m("0"), m(net), m("0"), m(collected), m("0"), m(cogs), profit,
                new BigDecimal("50.0"), m("0"));
    }

    private static ReportData branch(Summary s, String sku, String low) {
        return new ReportData(D1, D2, s, summary(0, "0", "0", "0", "0"), false,
                List.of(new TrendRow("2026-03-01", s.orders(), s.grossSales(), m("0"), m("0"), s.netSales(), s.cogs(),
                        s.grossProfit())),
                List.of(new ProductRow(sku, "Widget", s.orders(), s.netSales(), s.cogs(), s.grossProfit())),
                List.of(new PaymentRow("CASH", s.orders(), s.totalCollected())),
                new InventorySummary(3, 10, m("100"), 1, List.of(new LowStockRow(low, "Low item", 1, 5))));
    }

    @Test
    void everyBranchIsConvertedWithItsOwnRateThenAddedUp() {
        ReportData usd = branch(summary(2, "100", "100", "60", "100"), "SKU-1", "L-1");
        ReportData htg = branch(summary(1, "13000", "13000", "6500", "13000"), "SKU-1", "L-2");   // 130 HTG = 1 USD

        ReportData all = ReportConsolidator.consolidate(D1, D2, "USD", List.of(
                new Part("Main", "USD", BigDecimal.ONE, usd),
                new Part("Port-au-Prince", "HTG", new BigDecimal("0.00769231"), htg)));

        // 13000 * 0.00769231 = 100.00 (rounded to cents)
        assertThat(all.currency()).isEqualTo("USD");
        assertThat(all.scopeName()).isNull();
        assertThat(all.summary().orders()).isEqualTo(3);
        assertThat(all.summary().netSales()).isEqualByComparingTo("200.00");
        assertThat(all.summary().cogs()).isEqualByComparingTo("110.00");        // 60 + 50
        assertThat(all.summary().grossProfit()).isEqualByComparingTo("90.00");
        assertThat(all.summary().marginPct()).isEqualByComparingTo("45.0");     // recomputed, not averaged
        assertThat(all.summary().averageOrder()).isEqualByComparingTo("66.67"); // 200 / 3

        assertThat(all.branches()).hasSize(2);
        assertThat(all.branches().get(1).netSales()).isEqualByComparingTo("100.00");
        assertThat(all.branches().get(1).currency()).isEqualTo("HTG");

        assertThat(all.trend()).hasSize(1);                                      // same day merged
        assertThat(all.trend().get(0).net()).isEqualByComparingTo("200.00");
        assertThat(all.topProducts()).hasSize(1);                                // same SKU merged
        assertThat(all.topProducts().get(0).revenue()).isEqualByComparingTo("200.00");
        assertThat(all.payments().get(0).amount()).isEqualByComparingTo("200.00");
        assertThat(all.payments()).extracting("method").containsExactly("CASH", "CHECK", "CREDIT_CARD", "DEBIT_CARD");
    }

    @Test
    void inventoryIsConvertedAndLowStockNamesTheBranch() {
        ReportData usd = branch(summary(1, "10", "10", "5", "10"), "S", "L-1");
        ReportData htg = branch(summary(1, "10", "10", "5", "10"), "S", "L-2");
        ReportData all = ReportConsolidator.consolidate(D1, D2, "USD", List.of(
                new Part("Main", "USD", BigDecimal.ONE, usd), new Part("PaP", "HTG", new BigDecimal("0.01"), htg)));
        assertThat(all.inventory().products()).isEqualTo(6);
        assertThat(all.inventory().units()).isEqualTo(20);
        assertThat(all.inventory().value()).isEqualByComparingTo("101.00");     // 100 + 100 * 0.01
        assertThat(all.inventory().lowStock()).extracting("name")
                .containsExactlyInAnyOrder("Low item (Main)", "Low item (PaP)");
    }

    @Test
    void aBranchWithoutStockDataDoesNotHideTheOthers() {
        ReportData noStock = new ReportData(D1, D2, summary(0, "0", "0", "0", "0"), summary(0, "0", "0", "0", "0"),
                false, List.of(), List.of(), List.of(), null);
        ReportData withStock = branch(summary(1, "10", "10", "5", "10"), "S", "L");
        ReportData all = ReportConsolidator.consolidate(D1, D2, "USD", List.of(
                new Part("A", "USD", BigDecimal.ONE, noStock), new Part("B", "USD", BigDecimal.ONE, withStock)));
        assertThat(all.inventory()).isNotNull();
        assertThat(all.inventory().units()).isEqualTo(10);
        assertThat(ReportConsolidator.consolidate(D1, D2, "USD", List.of(
                new Part("A", "USD", BigDecimal.ONE, noStock))).inventory()).isNull();
    }

    @Test
    void registerResultsAreConvertedWithEachBranchRateAndEveryBranchIsListed() {
        java.util.UUID a = java.util.UUID.randomUUID();
        java.util.UUID b = java.util.UUID.randomUUID();
        var names = new java.util.LinkedHashMap<java.util.UUID, String>();
        names.put(a, "Main");
        names.put(b, "North");
        var rates = new java.util.LinkedHashMap<java.util.UUID, BigDecimal>();
        rates.put(a, BigDecimal.ONE);
        rates.put(b, m("0.50"));
        var rows = ReportConsolidator.registers(List.of(new FinanceClient.RegisterIn(b, 3, m("10.00"), m("40.00"), 1, 1)),
                names, rates);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).shifts()).isZero();
        assertThat(rows.get(1).over()).isEqualByComparingTo("5.00");
        assertThat(rows.get(1).shortage()).isEqualByComparingTo("20.00");
        assertThat(rows.get(1).awaitingReview()).isEqualTo(1);
    }

    @Test
    void unreachablePaymentServiceGivesNoRegisterFiguresInsteadOfZeros() {
        assertThat(ReportConsolidator.registers(null, new java.util.LinkedHashMap<>(), new java.util.LinkedHashMap<>())).isNull();
    }
}
