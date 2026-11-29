package com.isp.reporting.service;

import com.isp.reporting.service.ReportData.BranchRow;
import com.isp.reporting.service.ReportData.InventorySummary;
import com.isp.reporting.service.ReportData.LowStockRow;
import com.isp.reporting.service.ReportData.PaymentRow;
import com.isp.reporting.service.ReportData.ProductRow;
import com.isp.reporting.service.ReportData.Summary;
import com.isp.reporting.service.ReportData.TrendRow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the overall report: each branch's figures are converted to the business currency with ONE rate per branch
 * (the manual rate in force on the last day of the period, used for the previous period too so that growth reflects
 * sales and not currency moves), then added up. Amounts are converted, never summed across currencies.
 */
public final class ReportConsolidator {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** One branch's figures, in the branch currency, with the rate to the business currency. */
    public record Part(String branchName, String currency, BigDecimal rate, ReportData data) { }

    private ReportConsolidator() { }

    public static ReportData consolidate(LocalDate start, LocalDate end, String currency, List<Part> parts) {
        List<ReportData> scaled = parts.stream().map(p -> scale(p.data(), p.rate(), p.branchName())).toList();
        Summary cur = sum(scaled.stream().map(ReportData::summary).toList());
        Summary prev = sum(scaled.stream().map(ReportData::previous).toList());
        boolean byMonth = scaled.isEmpty() || scaled.get(0).trendByMonth();
        List<BranchRow> rows = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            Summary s = scaled.get(i).summary();
            Part p = parts.get(i);
            rows.add(new BranchRow(p.branchName(), p.currency(), p.rate(), s.orders(), s.netSales(), s.grossProfit(),
                    s.totalCollected()));
        }
        InventorySummary inv = mergeInventory(scaled.stream().map(ReportData::inventory).toList());
        return new ReportData(start, end, cur, prev, byMonth, mergeTrend(scaled), mergeProducts(scaled),
                mergePayments(scaled), inv, null, currency, null, rows, null);
    }

    // ------------------------------------------------------------------ finance snapshot
    /**
     * Cash-register results per branch, converted with that branch's rate. Every branch of the report is listed, also
     * those without a closed shift (zeros), so a missing line never looks like missing data.
     * @param results null when payment-service could not be reached
     */
    public static List<ReportData.RegisterRow> registers(List<FinanceClient.RegisterIn> results,
                                                         Map<java.util.UUID, String> names,
                                                         Map<java.util.UUID, BigDecimal> rates) {
        if (results == null) {
            return null;
        }
        Map<java.util.UUID, FinanceClient.RegisterIn> by = new LinkedHashMap<>();
        results.forEach(r -> by.put(r.branchId(), r));
        List<ReportData.RegisterRow> out = new ArrayList<>();
        names.forEach((id, name) -> {
            FinanceClient.RegisterIn r = by.get(id);
            BigDecimal rate = rates.getOrDefault(id, BigDecimal.ONE);
            out.add(r == null ? new ReportData.RegisterRow(name, 0, ZERO, ZERO, 0, 0)
                    : new ReportData.RegisterRow(name, r.shifts(), conv(r.over(), rate), conv(r.shortage(), rate),
                            r.flagged(), r.awaitingReview()));
        });
        return out;
    }

    // ------------------------------------------------------------------ conversion
    static BigDecimal conv(BigDecimal v, BigDecimal rate) {
        return v == null ? ZERO : v.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    /** The same figures with every amount multiplied by the rate (counts and the margin percentage are unchanged). */
    static ReportData scale(ReportData d, BigDecimal r, String branchName) {
        return new ReportData(d.start(), d.end(), scale(d.summary(), r), scale(d.previous(), r), d.trendByMonth(),
                d.trend().stream().map(t -> new TrendRow(t.label(), t.orders(), conv(t.gross(), r),
                        conv(t.discounts(), r), conv(t.returns(), r), conv(t.net(), r), conv(t.cogs(), r),
                        conv(t.profit(), r))).toList(),
                d.topProducts().stream().map(p -> new ProductRow(p.sku(), p.name(), p.units(), conv(p.revenue(), r),
                        conv(p.cost(), r), conv(p.profit(), r))).toList(),
                d.payments().stream().map(p -> new PaymentRow(p.method(), p.count(), conv(p.amount(), r))).toList(),
                d.inventory() == null ? null : scale(d.inventory(), r, branchName));
    }

    static Summary scale(Summary s, BigDecimal r) {
        return new Summary(s.orders(), conv(s.grossSales(), r), conv(s.discounts(), r), conv(s.returnedRevenue(), r),
                conv(s.netSales(), r), conv(s.tax(), r), conv(s.totalCollected(), r), conv(s.refunds(), r),
                conv(s.cogs(), r), conv(s.grossProfit(), r), s.marginPct(), conv(s.averageOrder(), r));
    }

    static InventorySummary scale(InventorySummary i, BigDecimal r, String branchName) {
        return new InventorySummary(i.products(), i.units(), conv(i.value(), r), i.outOfStock(),
                i.lowStock().stream().map(l -> new LowStockRow(l.sku(), l.name() + " (" + branchName + ")",
                        l.onHand(), l.minLevel())).toList(), i.conversions());
    }

    // ------------------------------------------------------------------ adding up (all in one currency)
    static Summary sum(List<Summary> list) {
        long orders = 0;
        BigDecimal gross = ZERO, disc = ZERO, ret = ZERO, net = ZERO, tax = ZERO, total = ZERO, refunds = ZERO,
                cogs = ZERO, profit = ZERO;
        for (Summary s : list) {
            orders += s.orders();
            gross = gross.add(s.grossSales());
            disc = disc.add(s.discounts());
            ret = ret.add(s.returnedRevenue());
            net = net.add(s.netSales());
            tax = tax.add(s.tax());
            total = total.add(s.totalCollected());
            refunds = refunds.add(s.refunds());
            cogs = cogs.add(s.cogs());
            profit = profit.add(s.grossProfit());
        }
        BigDecimal margin = net.signum() > 0 ? profit.multiply(HUNDRED).divide(net, 1, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(1);
        BigDecimal avg = orders > 0 ? total.divide(BigDecimal.valueOf(orders), 2, RoundingMode.HALF_UP) : ZERO;
        return new Summary(orders, gross, disc, ret, net, tax, total, refunds, cogs, profit, margin, avg);
    }

    static List<TrendRow> mergeTrend(List<ReportData> parts) {
        Map<String, TrendRow> by = new LinkedHashMap<>();
        for (ReportData d : parts) {
            for (TrendRow t : d.trend()) {
                by.merge(t.label(), t, (a, b) -> new TrendRow(a.label(), a.orders() + b.orders(),
                        a.gross().add(b.gross()), a.discounts().add(b.discounts()), a.returns().add(b.returns()),
                        a.net().add(b.net()), a.cogs().add(b.cogs()), a.profit().add(b.profit())));
            }
        }
        return new ArrayList<>(by.values());
    }

    /** Same SKU in several branches counts as one product. Each branch only gave its own top 10, which is enough here. */
    static List<ProductRow> mergeProducts(List<ReportData> parts) {
        Map<String, ProductRow> by = new LinkedHashMap<>();
        for (ReportData d : parts) {
            for (ProductRow p : d.topProducts()) {
                by.merge(p.sku(), p, (a, b) -> new ProductRow(a.sku(), a.name(), a.units() + b.units(),
                        a.revenue().add(b.revenue()), a.cost().add(b.cost()), a.profit().add(b.profit())));
            }
        }
        return by.values().stream().sorted(Comparator.comparing(ProductRow::revenue).reversed()).limit(10).toList();
    }

    static List<PaymentRow> mergePayments(List<ReportData> parts) {
        Map<String, PaymentRow> by = new LinkedHashMap<>();
        ReportDataService.METHODS.forEach(m -> by.put(m, new PaymentRow(m, 0, ZERO)));
        for (ReportData d : parts) {
            for (PaymentRow p : d.payments()) {
                by.merge(p.method(), p, (a, b) -> new PaymentRow(a.method(), a.count() + b.count(),
                        a.amount().add(b.amount())));
            }
        }
        return new ArrayList<>(by.values());
    }

    /** null when no branch could give its stock. */
    static InventorySummary mergeInventory(List<InventorySummary> list) {
        List<InventorySummary> ok = list.stream().filter(i -> i != null).toList();
        if (ok.isEmpty()) {
            return null;
        }
        List<LowStockRow> low = ok.stream().flatMap(i -> i.lowStock().stream())
                .sorted(Comparator.comparingInt(LowStockRow::onHand)).limit(25).toList();
        return new InventorySummary(ok.stream().mapToLong(InventorySummary::products).sum(),
                ok.stream().mapToLong(InventorySummary::units).sum(),
                ok.stream().map(InventorySummary::value).reduce(BigDecimal.ZERO, BigDecimal::add)
                        .setScale(2, RoundingMode.HALF_UP),
                ok.stream().mapToLong(InventorySummary::outOfStock).sum(), low, mergeConversions(ok));
    }

    /** Conversions of every branch added up (counts are plain numbers, no currency); null when no branch could tell. */
    private static ReportData.ConversionData mergeConversions(List<InventorySummary> ok) {
        List<ReportData.ConversionData> list = ok.stream().map(InventorySummary::conversions).filter(c -> c != null).toList();
        if (list.isEmpty()) {
            return null;
        }
        return new ReportData.ConversionData(list.stream().mapToLong(ReportData.ConversionData::count).sum(),
                list.stream().mapToLong(ReportData.ConversionData::cases).sum(),
                list.stream().mapToLong(ReportData.ConversionData::unitsAdded).sum(),
                list.stream().flatMap(c -> c.rows().stream())
                        .sorted(Comparator.comparing(ReportData.ConversionRow::date).reversed()).limit(50).toList());
    }
}
