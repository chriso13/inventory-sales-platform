package com.isp.credit.service;

import com.isp.credit.domain.CreditMath;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Credit figures for the weekly / monthly / annual reports (called by reporting-service). Balances "at the end of the
 * period" are rebuilt from the ledger and the repayment allocations, so a report for a past period shows what was true
 * then. Credit issued, repayments collected and outstanding receivables are kept apart, so nothing is counted twice.
 */
@Service
@Transactional(readOnly = true)
public class CreditReportService {

    public record OverdueRow(String customerName, String accountNumber, BigDecimal overdueAmount,
                             LocalDate oldestDueDate, long daysOverdue) { }

    public record UtilizationRow(String customerName, String accountNumber, BigDecimal creditLimit,
                                 BigDecimal outstanding, BigDecimal utilizationPercent) { }

    public record PaymentRow(LocalDate date, String reference, String customerName, String method, BigDecimal amount,
                             BigDecimal remainingAfter) { }

    public record CreditReport(LocalDate from, LocalDate to, long accounts, BigDecimal totalCreditExtended,
                               long purchaseCount, BigDecimal creditPurchases, long repaymentCount,
                               BigDecimal repayments, BigDecimal outstandingAtEnd, BigDecimal availableAtEnd,
                               List<OverdueRow> overdue, List<UtilizationRow> utilization, List<PaymentRow> payments) { }

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public CreditReportService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public CreditReport report(LocalDate from, LocalDate to) {
        Timestamp start = Timestamp.from(from.atStartOfDay(clock.getZone()).toInstant());
        Timestamp end = Timestamp.from(to.plusDays(1).atStartOfDay(clock.getZone()).toInstant());

        record Pair(long n, BigDecimal sum) { }
        Pair extended = jdbc.queryForObject("select count(*), coalesce(sum(credit_limit), 0) from credit_accounts "
                        + "where status <> 'CLOSED' and approved_at < ?",
                (rs, i) -> new Pair(rs.getLong(1), rs.getBigDecimal(2)), end);
        Pair bought = jdbc.queryForObject("select count(*), coalesce(sum(amount), 0) from credit_purchases "
                        + "where purchased_at >= ? and purchased_at < ? and status <> 'REVERSED'",
                (rs, i) -> new Pair(rs.getLong(1), rs.getBigDecimal(2)), start, end);
        Pair repaid = jdbc.queryForObject("select count(*), coalesce(sum(amount), 0) from credit_payments "
                        + "where status = 'SUCCEEDED' and completed_at >= ? and completed_at < ?",
                (rs, i) -> new Pair(rs.getLong(1), rs.getBigDecimal(2)), start, end);

        // each open account's balance at the end of the period = outstanding_after of its last ledger line before it
        List<UtilizationRow> rows = jdbc.query("select a.account_number, coalesce(c.display_name, 'Customer'), "
                + "a.credit_limit, coalesce((select t.outstanding_after from credit_transactions t "
                + "where t.account_id = a.id and t.created_at < ? order by t.created_at desc, t.seq desc limit 1), 0) "
                + "from credit_accounts a left join customer_refs c on c.customer_id = a.customer_id "
                + "where a.status <> 'CLOSED' and a.approved_at < ?",
                (rs, i) -> {
                    BigDecimal limit = rs.getBigDecimal(3);
                    BigDecimal out = rs.getBigDecimal(4);
                    return new UtilizationRow(rs.getString(2), rs.getString(1), limit, out,
                            CreditMath.utilizationPercent(limit, out));
                }, end, end);
        BigDecimal outstandingAtEnd = rows.stream().map(UtilizationRow::outstanding)
                .reduce(CreditMath.ZERO, BigDecimal::add);
        List<UtilizationRow> utilization = rows.stream()
                .sorted((x, y) -> y.utilizationPercent().compareTo(x.utilizationPercent()))
                .limit(100).toList();

        // unpaid part of each purchase at the end of the period, for purchases already past their due date
        List<OverdueRow> overdue = jdbc.query("select a.account_number, coalesce(c.display_name, 'Customer'), "
                + "sum(p.amount - coalesce((select sum(x.amount) from credit_allocations x "
                + "where x.purchase_id = p.id and x.created_at < ?), 0)) as owed, min(p.due_date) "
                + "from credit_purchases p join credit_accounts a on a.id = p.account_id "
                + "left join customer_refs c on c.customer_id = a.customer_id "
                + "where p.status <> 'REVERSED' and p.purchased_at < ? and p.due_date < ? "
                + "and p.amount - coalesce((select sum(x.amount) from credit_allocations x "
                + "where x.purchase_id = p.id and x.created_at < ?), 0) > 0 "
                + "group by a.account_number, c.display_name order by owed desc limit 100",
                (rs, i) -> {
                    LocalDate oldest = rs.getDate(4).toLocalDate();
                    return new OverdueRow(rs.getString(2), rs.getString(1), rs.getBigDecimal(3), oldest,
                            Math.max(0, ChronoUnit.DAYS.between(oldest, to)));
                }, end, end, java.sql.Date.valueOf(to), end);

        List<PaymentRow> payments = jdbc.query("select p.completed_at, p.reference, "
                + "coalesce(c.display_name, 'Customer'), p.method, p.amount, p.remaining_after "
                + "from credit_payments p left join customer_refs c on c.customer_id = p.customer_id "
                + "where p.status = 'SUCCEEDED' and p.completed_at >= ? and p.completed_at < ? "
                + "order by p.completed_at limit 200",
                (rs, i) -> new PaymentRow(rs.getTimestamp(1).toInstant().atZone(clock.getZone()).toLocalDate(),
                        rs.getString(2), rs.getString(3), rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6)),
                start, end);

        BigDecimal available = extended.sum().subtract(outstandingAtEnd);
        return new CreditReport(from, to, extended.n(), extended.sum(), bought.n(), bought.sum(), repaid.n(),
                repaid.sum(), outstandingAtEnd, available, overdue, utilization, payments);
    }
}
