package com.isp.reporting.service;

import com.isp.reporting.service.ReportData.InventorySummary;
import com.isp.reporting.service.ReportData.PaymentRow;
import com.isp.reporting.service.ReportData.ProductRow;
import com.isp.reporting.service.ReportData.Summary;
import com.isp.reporting.service.ReportData.TrendRow;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Turns the facts into the figures of a report. A "day" is a calendar day in the business time zone. */
@Service
public class ReportDataService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    static final List<String> METHODS = List.of("CASH", "CHECK", "CREDIT_CARD", "DEBIT_CARD");

    private final JdbcTemplate jdbc;

    public ReportDataService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ReportData build(LocalDate start, LocalDate end, ZoneId zone, InventorySummary inventory) {
        return build(start, end, zone, inventory, null);
    }

    /** @param branch only this branch's figures; null = every branch added up (same currency only) */
    public ReportData build(LocalDate start, LocalDate end, ZoneId zone, InventorySummary inventory, UUID branch) {
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        LocalDate prevEnd = start.minusDays(1);
        LocalDate prevStart = prevEnd.minusDays(days - 1);
        boolean byMonth = days > 62;
        return new ReportData(start, end, summary(start, end, zone, branch),
                summary(prevStart, prevEnd, zone, branch), byMonth, trend(start, end, zone, byMonth, branch),
                topProducts(start, end, zone, branch), payments(start, end, zone, branch), inventory);
    }

    // ------------------------------------------------------------------ summary
    Summary summary(LocalDate start, LocalDate end, ZoneId zone) {
        return summary(start, end, zone, null);
    }

    Summary summary(LocalDate start, LocalDate end, ZoneId zone, UUID branch) {
        Timestamp from = from(start, zone);
        Timestamp to = to(end, zone);
        Map<String, Object> s = jdbc.queryForMap("""
                select count(*) as orders, coalesce(sum(subtotal),0) as gross, coalesce(sum(discount),0) as discounts,
                       coalesce(sum(tax),0) as tax, coalesce(sum(total),0) as total, coalesce(sum(cogs),0) as cogs
                from sale_facts where completed_at >= ? and completed_at < ?""" + and(branch, "branch_id"),
                args(branch, from, to));
        Map<String, Object> r = jdbc.queryForMap("""
                select coalesce(sum(amount),0) as refunds, coalesce(sum(revenue_ex_tax),0) as revenue,
                       coalesce(sum(cost),0) as cost
                from return_facts where returned_at >= ? and returned_at < ?""" + and(branch, "branch_id"),
                args(branch, from, to));
        long orders = ((Number) s.get("orders")).longValue();
        BigDecimal gross = money(s.get("gross"));
        BigDecimal discounts = money(s.get("discounts"));
        BigDecimal returnedRevenue = money(r.get("revenue"));
        BigDecimal net = gross.subtract(discounts).subtract(returnedRevenue);
        BigDecimal cogs = money(s.get("cogs")).subtract(money(r.get("cost")));
        BigDecimal profit = net.subtract(cogs);
        BigDecimal margin = net.signum() > 0 ? profit.multiply(HUNDRED).divide(net, 1, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(1);
        BigDecimal total = money(s.get("total"));
        BigDecimal avg = orders > 0 ? total.divide(BigDecimal.valueOf(orders), 2, RoundingMode.HALF_UP) : ZERO;
        return new Summary(orders, gross, discounts, returnedRevenue, net, money(s.get("tax")), total,
                money(r.get("refunds")), cogs, profit, margin, avg);
    }

    // ------------------------------------------------------------------ trend (per day, or per month for long periods)
    List<TrendRow> trend(LocalDate start, LocalDate end, ZoneId zone, boolean byMonth) {
        return trend(start, end, zone, byMonth, null);
    }

    List<TrendRow> trend(LocalDate start, LocalDate end, ZoneId zone, boolean byMonth, UUID branch) {
        String pattern = byMonth ? "YYYY-MM" : "YYYY-MM-DD";
        Timestamp from = from(start, zone);
        Timestamp to = to(end, zone);
        Map<String, long[]> orders = new LinkedHashMap<>();
        Map<String, BigDecimal[]> sales = new LinkedHashMap<>();   // gross, discounts, cogs
        jdbc.query("select to_char(completed_at at time zone ?, '" + pattern + "') as k, count(*), sum(subtotal), "
                        + "sum(discount), sum(cogs) from sale_facts where completed_at >= ? and completed_at < ?"
                        + and(branch, "branch_id") + " group by 1",
                rs -> {
                    String k = rs.getString(1);
                    orders.put(k, new long[]{rs.getLong(2)});
                    sales.put(k, new BigDecimal[]{rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5)});
                }, args(branch, zone.getId(), from, to));
        Map<String, BigDecimal[]> returns = new LinkedHashMap<>();  // revenue, cost
        jdbc.query("select to_char(returned_at at time zone ?, '" + pattern + "') as k, sum(revenue_ex_tax), sum(cost) "
                        + "from return_facts where returned_at >= ? and returned_at < ?"
                        + and(branch, "branch_id") + " group by 1",
                rs -> {
                    returns.put(rs.getString(1), new BigDecimal[]{rs.getBigDecimal(2), rs.getBigDecimal(3)});
                }, args(branch, zone.getId(), from, to));

        List<TrendRow> rows = new ArrayList<>();
        for (String key : keys(start, end, byMonth)) {
            BigDecimal[] sl = sales.getOrDefault(key, new BigDecimal[]{ZERO, ZERO, ZERO});
            BigDecimal[] rt = returns.getOrDefault(key, new BigDecimal[]{ZERO, ZERO});
            BigDecimal net = sl[0].subtract(sl[1]).subtract(rt[0]);
            BigDecimal cogs = sl[2].subtract(rt[1]);
            rows.add(new TrendRow(key, orders.containsKey(key) ? orders.get(key)[0] : 0, sl[0], sl[1], rt[0], net,
                    cogs, net.subtract(cogs)));
        }
        return rows;
    }

    /** Every day (or month) of the period, so empty days show as zero instead of disappearing. */
    static List<String> keys(LocalDate start, LocalDate end, boolean byMonth) {
        List<String> keys = new ArrayList<>();
        if (byMonth) {
            for (YearMonth m = YearMonth.from(start); !m.isAfter(YearMonth.from(end)); m = m.plusMonths(1)) {
                keys.add(m.toString());
            }
        } else {
            for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                keys.add(d.toString());
            }
        }
        return keys;
    }

    // ------------------------------------------------------------------ top products (net of returns)
    List<ProductRow> topProducts(LocalDate start, LocalDate end, ZoneId zone) {
        return topProducts(start, end, zone, null);
    }

    List<ProductRow> topProducts(LocalDate start, LocalDate end, ZoneId zone, UUID branch) {
        Timestamp from = from(start, zone);
        Timestamp to = to(end, zone);
        Map<String, long[]> units = new LinkedHashMap<>();
        Map<String, BigDecimal[]> money = new LinkedHashMap<>();   // revenue, cost
        Map<String, String> names = new LinkedHashMap<>();
        jdbc.query("""
                select l.sku, max(l.name), sum(l.quantity), sum(l.quantity * l.unit_price),
                       sum(l.quantity * l.unit_cost)
                from sale_line_facts l join sale_facts s on s.sale_id = l.sale_id
                where s.completed_at >= ? and s.completed_at < ?""" + and(branch, "s.branch_id") + " group by l.sku", rs -> {
            String sku = rs.getString(1);
            names.put(sku, rs.getString(2));
            units.put(sku, new long[]{rs.getLong(3)});
            money.put(sku, new BigDecimal[]{rs.getBigDecimal(4), rs.getBigDecimal(5)});
        }, args(branch, from, to));
        jdbc.query("""
                select l.sku, max(l.name), sum(l.quantity), sum(l.quantity * l.unit_price),
                       sum(l.quantity * l.unit_cost)
                from return_line_facts l join return_facts r on r.return_id = l.return_id
                where r.returned_at >= ? and r.returned_at < ?""" + and(branch, "r.branch_id") + " group by l.sku", rs -> {
            String sku = rs.getString(1);
            names.putIfAbsent(sku, rs.getString(2));
            units.computeIfAbsent(sku, k -> new long[]{0})[0] -= rs.getLong(3);
            BigDecimal[] m = money.computeIfAbsent(sku, k -> new BigDecimal[]{ZERO, ZERO});
            m[0] = m[0].subtract(rs.getBigDecimal(4));
            m[1] = m[1].subtract(rs.getBigDecimal(5));
        }, args(branch, from, to));

        return units.keySet().stream()
                .map(sku -> {
                    BigDecimal[] m = money.get(sku);
                    return new ProductRow(sku, names.get(sku), units.get(sku)[0], m[0].setScale(2, RoundingMode.HALF_UP),
                            m[1].setScale(2, RoundingMode.HALF_UP),
                            m[0].subtract(m[1]).setScale(2, RoundingMode.HALF_UP));
                })
                .sorted(Comparator.comparing(ProductRow::revenue).reversed())
                .limit(10).toList();
    }

    // ------------------------------------------------------------------ payments by method
    List<PaymentRow> payments(LocalDate start, LocalDate end, ZoneId zone) {
        return payments(start, end, zone, null);
    }

    List<PaymentRow> payments(LocalDate start, LocalDate end, ZoneId zone, UUID branch) {
        Map<String, PaymentRow> byMethod = new LinkedHashMap<>();
        METHODS.forEach(m -> byMethod.put(m, new PaymentRow(m, 0, ZERO)));
        jdbc.query("select method, count(*), sum(amount) from payment_facts where received_at >= ? and received_at < ?"
                + and(branch, "branch_id") + " group by method", rs -> {
            byMethod.put(rs.getString(1), new PaymentRow(rs.getString(1), rs.getLong(2), money(rs.getBigDecimal(3))));
        }, args(branch, from(start, zone), to(end, zone)));
        return new ArrayList<>(byMethod.values());
    }

    // ------------------------------------------------------------------ helpers
    /** " and <column> = ?" when the figures are for one branch, nothing when they are for every branch. */
    private static String and(UUID branch, String column) {
        return branch == null ? "" : " and " + column + " = ?";
    }

    /** The query parameters, with the branch last (the order of the placeholders produced by and()). */
    private static Object[] args(UUID branch, Object... base) {
        if (branch == null) {
            return base;
        }
        Object[] all = java.util.Arrays.copyOf(base, base.length + 1);
        all[base.length] = branch;
        return all;
    }

    private static Timestamp from(LocalDate start, ZoneId zone) {
        return Timestamp.from(start.atStartOfDay(zone).toInstant());
    }

    private static Timestamp to(LocalDate end, ZoneId zone) {
        return Timestamp.from(end.plusDays(1).atStartOfDay(zone).toInstant());
    }

    private static BigDecimal money(Object o) {
        return o == null ? ZERO : ((BigDecimal) o).setScale(2, RoundingMode.HALF_UP);
    }
}
