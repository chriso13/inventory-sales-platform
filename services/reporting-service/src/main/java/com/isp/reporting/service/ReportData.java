package com.isp.reporting.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Everything a report shows, already computed. Renderers only format it. */
public record ReportData(LocalDate start, LocalDate end, Summary summary, Summary previous, boolean trendByMonth,
                         List<TrendRow> trend, List<ProductRow> topProducts, List<PaymentRow> payments,
                         InventorySummary inventory, CreditData credit, String currency, String scopeName,
                         List<BranchRow> branches, FinanceData finance) {

    /** Without the branch fields (older callers, tests): US dollars, no branch name, no branch table. */
    public ReportData(LocalDate start, LocalDate end, Summary summary, Summary previous, boolean trendByMonth,
                      List<TrendRow> trend, List<ProductRow> topProducts, List<PaymentRow> payments,
                      InventorySummary inventory, CreditData credit) {
        this(start, end, summary, previous, trendByMonth, trend, topProducts, payments, inventory, credit, "USD",
                null, List.of(), null);
    }

    /** Same report without the credit section (older callers, tests). */
    public ReportData(LocalDate start, LocalDate end, Summary summary, Summary previous, boolean trendByMonth,
                      List<TrendRow> trend, List<ProductRow> topProducts, List<PaymentRow> payments,
                      InventorySummary inventory) {
        this(start, end, summary, previous, trendByMonth, trend, topProducts, payments, inventory, null);
    }

    /** What the amounts are in and whose figures these are (a branch name; null = the whole business). */
    public ReportData withScope(String currency, String scopeName, List<BranchRow> branches) {
        return new ReportData(start, end, summary, previous, trendByMonth, trend, topProducts, payments, inventory,
                credit, currency, scopeName, branches == null ? List.of() : branches, finance);
    }

    public ReportData withInventory(InventorySummary inventory) {
        return new ReportData(start, end, summary, previous, trendByMonth, trend, topProducts, payments, inventory,
                credit, currency, scopeName, branches, finance);
    }

    public ReportData withFinance(FinanceData finance) {
        return new ReportData(start, end, summary, previous, trendByMonth, trend, topProducts, payments, inventory,
                credit, currency, scopeName, branches, finance);
    }

    public ReportData withCredit(CreditData credit) {
        return new ReportData(start, end, summary, previous, trendByMonth, trend, topProducts, payments, inventory,
                credit, currency, scopeName, branches, finance);
    }

    /** One line of the "by branch" table of an overall report. Amounts are already in the report currency. */
    public record BranchRow(String name, String currency, BigDecimal rate, long orders, BigDecimal netSales,
                            BigDecimal grossProfit, BigDecimal totalCollected) { }

    /** netSales = gross - discounts - returned revenue (all without tax); profit = netSales - cost of goods sold. */
    public record Summary(long orders, BigDecimal grossSales, BigDecimal discounts, BigDecimal returnedRevenue,
                          BigDecimal netSales, BigDecimal tax, BigDecimal totalCollected, BigDecimal refunds,
                          BigDecimal cogs, BigDecimal grossProfit, BigDecimal marginPct, BigDecimal averageOrder) { }

    public record TrendRow(String label, long orders, BigDecimal gross, BigDecimal discounts, BigDecimal returns,
                           BigDecimal net, BigDecimal cogs, BigDecimal profit) { }

    public record ProductRow(String sku, String name, long units, BigDecimal revenue, BigDecimal cost,
                             BigDecimal profit) { }

    public record PaymentRow(String method, long count, BigDecimal amount) { }

    public record LowStockRow(String sku, String name, int onHand, int minLevel) { }

    /** null when inventory-service could not be reached. */
    public record InventorySummary(long products, long units, BigDecimal value, long outOfStock,
                                   List<LowStockRow> lowStock, ConversionData conversions) {
        public InventorySummary(long products, long units, BigDecimal value, long outOfStock, List<LowStockRow> lowStock) {
            this(products, units, value, outOfStock, lowStock, null);
        }
    }

    /** Wholesale-to-retail conversions of the report period (an internal transfer: not a sale, a purchase or revenue). */
    public record ConversionRow(String number, String sku, String name, int cases, int unitsPerCase, int unitsAdded,
                                String performedBy, String date) { }

    /** null when inventory-service could not be reached; count 0 = no conversion in the period. */
    public record ConversionData(long count, long cases, long unitsAdded, List<ConversionRow> rows) { }

    // ---- customer credit (read from credit-service; null when it could not be reached) ----
    public record CreditOverdueRow(String customerName, String accountNumber, BigDecimal overdueAmount,
                                   LocalDate oldestDueDate, long daysOverdue) { }

    public record CreditUtilizationRow(String customerName, String accountNumber, BigDecimal creditLimit,
                                       BigDecimal outstanding, BigDecimal utilizationPercent) { }

    public record CreditPaymentRow(LocalDate date, String reference, String customerName, String method,
                                   BigDecimal amount, BigDecimal remainingAfter) { }

    /** Credit extended, credit purchases, repayments and receivables are separate figures: never add them up. */
    public record CreditData(LocalDate from, LocalDate to, long accounts, BigDecimal totalCreditExtended,
                             long purchaseCount, BigDecimal creditPurchases, long repaymentCount,
                             BigDecimal repayments, BigDecimal outstandingAtEnd, BigDecimal availableAtEnd,
                             List<CreditOverdueRow> overdue, List<CreditUtilizationRow> utilization,
                             List<CreditPaymentRow> payments) { }

    // ---- finance snapshot (payables, receivables, cash registers); each part is null when its service was unreachable ----
    /** What the business owes suppliers at period end, in the currency of the bills (never converted). */
    public record PayableRow(String currency, BigDecimal notDue, BigDecimal days1to30, BigDecimal days31to60,
                             BigDecimal days61to90, BigDecimal over90, BigDecimal total, int bills) { }

    /** What customers owe at period end, in the buckets of days past due. */
    public record ReceivableRow(BigDecimal notDue, BigDecimal days1to30, BigDecimal days31to60, BigDecimal days61to90,
                                BigDecimal over90, BigDecimal total, int purchases) { }

    /** One branch's closed shifts of the period; amounts converted to the report currency. */
    public record RegisterRow(String branchName, long shifts, BigDecimal over, BigDecimal shortage, long flagged,
                              long awaitingReview) { }

    public record FinanceData(List<PayableRow> payables, ReceivableRow receivables, List<RegisterRow> registers) { }
}
