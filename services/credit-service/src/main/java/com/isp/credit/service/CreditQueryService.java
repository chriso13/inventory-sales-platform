package com.isp.credit.service;

import com.isp.common.web.BusinessException;
import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditMath;
import com.isp.credit.domain.CreditStatus;
import com.isp.credit.domain.CreditTransaction;
import com.isp.credit.domain.CustomerRef;
import com.isp.credit.domain.TransactionType;
import com.isp.credit.repo.CreditAccountRepository;
import com.isp.credit.repo.CreditPaymentRepository;
import com.isp.credit.repo.CreditPurchaseRepository;
import com.isp.credit.repo.CreditTransactionRepository;
import com.isp.credit.repo.CustomerRefRepository;
import com.isp.credit.web.Dtos.AccountDto;
import com.isp.credit.web.Dtos.BalanceDto;
import com.isp.credit.web.Dtos.CustomerOptionDto;
import com.isp.credit.web.Dtos.DashRow;
import com.isp.credit.web.Dtos.DashboardDto;
import com.isp.credit.web.Dtos.PaymentDto;
import com.isp.credit.web.Dtos.PurchaseDto;
import com.isp.credit.web.Dtos.StatementDto;
import com.isp.credit.web.Dtos.TransactionDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Everything that only reads: account views, ledger, statements, the dashboard. */
@Service
@Transactional(readOnly = true)
public class CreditQueryService {

    private final CreditAccountRepository accounts;
    private final CustomerRefRepository customers;
    private final CreditPurchaseRepository purchases;
    private final CreditPaymentRepository payments;
    private final CreditTransactionRepository transactions;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public CreditQueryService(CreditAccountRepository accounts, CustomerRefRepository customers,
                              CreditPurchaseRepository purchases, CreditPaymentRepository payments,
                              CreditTransactionRepository transactions, JdbcTemplate jdbc, Clock clock) {
        this.accounts = accounts;
        this.customers = customers;
        this.purchases = purchases;
        this.payments = payments;
        this.transactions = transactions;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private String nameOf(UUID customerId) {
        return customers.findById(customerId).map(CustomerRef::getDisplayName).orElse("Customer");
    }

    public AccountDto view(CreditAccount a) {
        return AccountDto.from(a, nameOf(a.getCustomerId()), today());
    }

    private CreditAccount find(UUID id) {
        return accounts.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.credit_account_not_found"));
    }

    public AccountDto account(UUID id) {
        return view(find(id));
    }

    public AccountDto byCustomer(UUID customerId) {
        return view(accounts.findByCustomerId(customerId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.credit_account_not_found")));
    }

    public BalanceDto balance(UUID id) {
        return BalanceDto.from(account(id));
    }

    public BalanceDto balanceByCustomer(UUID customerId) {
        return BalanceDto.from(byCustomer(customerId));
    }

    public Page<AccountDto> list(String q, CreditStatus status, Pageable pageable) {
        String like = "%" + (q == null ? "" : q.trim().toLowerCase(Locale.ROOT)) + "%";
        Page<CreditAccount> page = status == null ? accounts.search(like, pageable)
                : accounts.searchByStatus(like, status, pageable);
        Map<UUID, String> names = customers.findAllById(page.getContent().stream().map(CreditAccount::getCustomerId)
                        .toList()).stream().collect(Collectors.toMap(CustomerRef::getCustomerId,
                CustomerRef::getDisplayName));
        LocalDate today = today();
        return page.map(a -> AccountDto.from(a, names.getOrDefault(a.getCustomerId(), "Customer"), today));
    }

    public Page<CustomerOptionDto> customersWithoutAccount(String q, Pageable pageable) {
        String like = "%" + (q == null ? "" : q.trim().toLowerCase(Locale.ROOT)) + "%";
        return customers.searchWithoutAccount(like, pageable)
                .map(c -> new CustomerOptionDto(c.getCustomerId(), c.getCustomerNumber(), c.getDisplayName()));
    }

    public Page<TransactionDto> transactions(UUID accountId, TransactionType type, Pageable pageable) {
        find(accountId);
        return (type == null ? transactions.findByAccountIdOrderByCreatedAtDescSeqDesc(accountId, pageable)
                : transactions.findByAccountIdAndTypeOrderByCreatedAtDescSeqDesc(accountId, type, pageable))
                .map(TransactionDto::from);
    }

    public Page<PaymentDto> payments(UUID accountId, Pageable pageable) {
        find(accountId);
        return payments.findByAccountIdOrderByCreatedAtDesc(accountId, pageable).map(PaymentDto::from);
    }

    public PaymentDto payment(UUID paymentId) {
        return PaymentDto.from(payments.findById(paymentId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.credit_payment_not_found")));
    }

    public List<PurchaseDto> purchases(UUID accountId) {
        find(accountId);
        LocalDate today = today();
        return purchases.findByAccountIdOrderByPurchasedAtDesc(accountId).stream()
                .map(p -> PurchaseDto.from(p, today)).toList();
    }

    // ------------------------------------------------------------------ statement
    public StatementDto statement(UUID accountId, LocalDate from, LocalDate to) {
        CreditAccount a = find(accountId);
        LocalDate today = today();
        LocalDate end = to == null ? today : to;
        LocalDate start = from == null ? end.minusDays(30) : from;
        if (start.isAfter(end)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.invalid_period");
        }
        ZoneId zone = clock.getZone();
        Instant fromAt = start.atStartOfDay(zone).toInstant();
        Instant toAt = end.plusDays(1).atStartOfDay(zone).toInstant();

        List<BigDecimal> before = jdbc.queryForList("select outstanding_after from credit_transactions "
                        + "where account_id = ? and created_at < ? order by created_at desc, seq desc limit 1",
                BigDecimal.class, accountId, java.sql.Timestamp.from(fromAt));
        BigDecimal opening = before.isEmpty() ? CreditMath.ZERO : before.get(0);

        List<CreditTransaction> rows = transactions.between(accountId, fromAt, toAt);
        BigDecimal purchasesTotal = sum(rows, TransactionType.PURCHASE);
        BigDecimal repaymentsTotal = sum(rows, TransactionType.REPAYMENT);
        BigDecimal reversals = sum(rows, TransactionType.REVERSAL);
        BigDecimal writtenOff = sum(rows, TransactionType.WRITE_OFF);
        BigDecimal closing = rows.isEmpty() ? opening : rows.get(rows.size() - 1).getOutstandingAfter();

        List<PurchaseDto> purchaseRows = purchases.findByAccountIdOrderByPurchasedAtDesc(accountId).stream()
                .filter(p -> !p.getPurchasedAt().isBefore(fromAt) && p.getPurchasedAt().isBefore(toAt))
                .map(p -> PurchaseDto.from(p, today)).toList();
        List<PaymentDto> paymentRows = payments.findByAccountIdOrderByCreatedAtAsc(accountId).stream()
                .filter(p -> !p.getCreatedAt().isBefore(fromAt) && p.getCreatedAt().isBefore(toAt))
                .map(PaymentDto::from).toList();
        return new StatementDto(view(a), start, end, opening, purchasesTotal.subtract(reversals), repaymentsTotal,
                closing, rows.stream().map(TransactionDto::from).toList(), purchaseRows, paymentRows, Instant.now(),
                writtenOff);
    }

    private static BigDecimal sum(List<CreditTransaction> rows, TransactionType type) {
        return rows.stream().filter(r -> r.getType() == type).map(CreditTransaction::getAmount)
                .reduce(CreditMath.ZERO, BigDecimal::add);
    }

    /** The statement as a spreadsheet-friendly CSV file. */
    public String statementCsv(UUID accountId, LocalDate from, LocalDate to) {
        StatementDto s = statement(accountId, from, to);
        StringBuilder out = new StringBuilder();
        out.append("Credit statement\n");
        out.append(csv("Customer", s.account().customerName())).append('\n');
        out.append(csv("Account", s.account().accountNumber())).append('\n');
        out.append(csv("Period", s.from() + " to " + s.to())).append('\n');
        out.append(csv("Opening balance", s.openingBalance().toPlainString())).append('\n');
        out.append(csv("Closing balance", s.closingBalance().toPlainString())).append('\n');
        out.append(csv("Credit limit", s.account().creditLimit().toPlainString())).append('\n');
        out.append(csv("Available credit", s.account().available().toPlainString())).append("\n\n");
        out.append("Date,Type,Reference,Description,Amount,Outstanding after,Available after\n");
        for (TransactionDto t : s.entries()) {
            out.append(csv(t.createdAt().atZone(clock.getZone()).toLocalDateTime().withNano(0).toString(),
                    t.type().name(), t.referenceNumber(), t.description(), t.amount().toPlainString(),
                    t.outstandingAfter().toPlainString(), t.availableAfter().toPlainString())).append('\n');
        }
        out.append("\nProducts bought on credit\nSale,Date,Due date,Product,SKU,Quantity,Unit price\n");
        for (PurchaseDto p : s.purchases()) {
            if (p.lines().isEmpty()) {
                out.append(csv(p.saleNumber(), p.purchasedAt().atZone(clock.getZone()).toLocalDate().toString(),
                        p.dueDate().toString(), "", "", "", p.amount().toPlainString())).append('\n');
            }
            p.lines().forEach(l -> out.append(csv(p.saleNumber(),
                    p.purchasedAt().atZone(clock.getZone()).toLocalDate().toString(), p.dueDate().toString(),
                    l.name(), l.sku(), String.valueOf(l.quantity()), l.unitPrice().toPlainString())).append('\n'));
        }
        return out.toString();
    }

    /** CSV line; values that start with = + - @ are prefixed so a spreadsheet never runs them as a formula. */
    private static String csv(String... cells) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            String v = cells[i] == null ? "" : cells[i];
            if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0 && !v.matches("-?\\d+(\\.\\d+)?")) {
                v = "'" + v;
            }
            if (i > 0) {
                b.append(',');
            }
            b.append('"').append(v.replace("\"", "\"\"")).append('"');
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ dashboard
    public DashboardDto dashboard() {
        record Totals(BigDecimal approved, BigDecimal used, BigDecimal outstanding, BigDecimal available,
                      BigDecimal repaid, long active, long suspended, long withBalance, long fullyRepaid,
                      long nearLimit) { }
        Totals t = jdbc.queryForObject("select "
                + "coalesce(sum(credit_limit) filter (where status <> 'CLOSED'), 0), "
                + "coalesce(sum(total_credit_used), 0), coalesce(sum(outstanding), 0), "
                + "coalesce(sum(credit_limit - outstanding) filter (where status <> 'CLOSED'), 0), "
                + "coalesce(sum(total_repaid), 0), "
                + "count(*) filter (where status = 'ACTIVE'), count(*) filter (where status = 'SUSPENDED'), "
                + "count(*) filter (where outstanding > 0), "
                + "count(*) filter (where total_credit_used > 0 and outstanding = 0 and status <> 'CLOSED'), "
                + "count(*) filter (where status = 'ACTIVE' and credit_limit > 0 and outstanding * 5 >= credit_limit * 4) "
                + "from credit_accounts",
                (rs, i) -> new Totals(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getLong(6), rs.getLong(7), rs.getLong(8),
                        rs.getLong(9), rs.getLong(10)));
        Map<String, Object> overdue = jdbc.queryForMap("select count(distinct account_id) as n, "
                + "coalesce(sum(remaining), 0) as amount from credit_purchases "
                + "where status = 'OPEN' and remaining > 0 and due_date < ?", Date.valueOf(today()));

        String select = "select a.id, a.customer_id, coalesce(c.display_name, 'Customer'), a.credit_limit, "
                + "a.outstanding, a.status from credit_accounts a "
                + "left join customer_refs c on c.customer_id = a.customer_id where ";
        RowMapper<DashRow> map = (rs, i) -> {
            BigDecimal limit = rs.getBigDecimal(4);
            BigDecimal out = rs.getBigDecimal(5);
            return new DashRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), limit, out,
                    CreditMath.available(limit, out), CreditMath.utilizationPercent(limit, out),
                    CreditStatus.valueOf(rs.getString(6)));
        };
        List<DashRow> withBalance = jdbc.query(select + "a.outstanding > 0 order by a.outstanding desc limit 10", map);
        List<DashRow> repaid = jdbc.query(select + "a.total_credit_used > 0 and a.outstanding = 0 "
                + "and a.status <> 'CLOSED' order by a.updated_at desc limit 10", map);
        List<DashRow> suspended = jdbc.query(select + "a.status = 'SUSPENDED' order by a.updated_at desc limit 10", map);
        List<DashRow> near = jdbc.query(select + "a.status = 'ACTIVE' and a.credit_limit > 0 "
                + "and a.outstanding * 5 >= a.credit_limit * 4 order by a.outstanding / a.credit_limit desc limit 10", map);
        return new DashboardDto(t.approved(), t.used(), t.outstanding(), t.available(), t.repaid(), t.active(),
                t.suspended(), t.withBalance(), t.fullyRepaid(), t.nearLimit(),
                ((Number) overdue.get("n")).longValue(), (BigDecimal) overdue.get("amount"),
                withBalance, repaid, suspended, near);
    }
}
