package com.isp.credit.service;

import com.isp.common.web.BusinessException;
import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditMath;
import com.isp.credit.domain.CreditPurchase;
import com.isp.credit.domain.CreditStatus;
import com.isp.credit.domain.PurchaseStatus;
import com.isp.credit.domain.TransactionType;
import com.isp.credit.repo.CreditAccountRepository;
import com.isp.credit.repo.CreditPurchaseRepository;
import com.isp.credit.web.Dtos.ReceivableAgingDto;
import com.isp.credit.web.Dtos.ReceivableAgingRow;
import com.isp.messaging.EventTypes;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Accounts receivable on top of customer credit: the aging of what is owed, and bad-debt write-offs. */
@Service
public class ReceivableService {

    private final CreditAccountRepository accounts;
    private final CreditPurchaseRepository purchases;
    private final Ledger ledger;
    private final CreditEvents events;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ReceivableService(CreditAccountRepository accounts, CreditPurchaseRepository purchases, Ledger ledger,
                             CreditEvents events, JdbcTemplate jdbc, Clock clock) {
        this.accounts = accounts;
        this.purchases = purchases;
        this.ledger = ledger;
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 0 not yet due, 1: 1-30 days late, 2: 31-60, 3: 61-90, 4: over 90. */
    public static int bucket(long daysLate) {
        return daysLate <= 0 ? 0 : daysLate <= 30 ? 1 : daysLate <= 60 ? 2 : daysLate <= 90 ? 3 : 4;
    }

    /**
     * @param branchId only the purchases made in this branch (null = every branch, head office)
     * @param asOf     the day to measure lateness from (null = today)
     */
    @Transactional(readOnly = true)
    public ReceivableAgingDto aging(UUID branchId, LocalDate asOf) {
        LocalDate day = asOf != null ? asOf : LocalDate.now(clock);
        List<Object[]> rows = new ArrayList<>();
        jdbc.query("select a.id, a.customer_id, coalesce(c.display_name, 'Customer'), p.due_date, p.remaining "
                        + "from credit_purchases p join credit_accounts a on a.id = p.account_id "
                        + "left join customer_refs c on c.customer_id = a.customer_id "
                        + "where p.status = 'OPEN' and p.remaining > 0 and (?::uuid is null or p.branch_id = ?::uuid)",
                rs -> {
                    rows.add(new Object[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                            rs.getDate(4).toLocalDate(), rs.getBigDecimal(5)});
                }, branchId, branchId);
        Map<UUID, BigDecimal[]> byAccount = new LinkedHashMap<>();
        Map<UUID, Object[]> who = new LinkedHashMap<>();
        Map<UUID, Integer> counts = new LinkedHashMap<>();
        BigDecimal[] all = zeros();
        for (Object[] r : rows) {
            UUID acc = (UUID) r[0];
            int b = bucket(ChronoUnit.DAYS.between((LocalDate) r[3], day));
            BigDecimal[] v = byAccount.computeIfAbsent(acc, k -> zeros());
            v[b] = v[b].add((BigDecimal) r[4]);
            all[b] = all[b].add((BigDecimal) r[4]);
            who.putIfAbsent(acc, new Object[] {r[1], r[2]});
            counts.merge(acc, 1, Integer::sum);
        }
        List<ReceivableAgingRow> out = new ArrayList<>();
        byAccount.forEach((acc, v) -> out.add(row(acc, (UUID) who.get(acc)[0], (String) who.get(acc)[1], v,
                counts.get(acc))));
        out.sort(Comparator.comparing(ReceivableAgingRow::total).reversed());
        return new ReceivableAgingDto(day, branchId == null, out, row(null, null, null, all, rows.size()));
    }

    /** Head office gives up an overdue purchase. The account is suspended so nothing more is sold on credit. */
    @Transactional
    public CreditPurchase writeOff(UUID purchaseId, String reason, Actor actor) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.reason_required");
        }
        // the account is locked first, and the purchase is loaded only after that: a repayment may have just arrived
        List<UUID> owner = jdbc.queryForList("select account_id from credit_purchases where id = ?", UUID.class,
                purchaseId);
        if (owner.isEmpty()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.credit_purchase_not_found");
        }
        CreditAccount a = accounts.lockById(owner.get(0)).orElseThrow();
        CreditPurchase p = purchases.findById(purchaseId).orElseThrow();
        if (p.getStatus() != PurchaseStatus.OPEN || p.getRemaining().signum() <= 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.writeoff_not_open");
        }
        if (!p.getDueDate().isBefore(LocalDate.now(clock))) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.writeoff_not_overdue");
        }
        BigDecimal amount = p.getRemaining();
        a.writeOff(amount);
        p.setWrittenOff(amount);
        p.setRemaining(CreditMath.ZERO);
        p.setStatus(PurchaseStatus.WRITTEN_OFF);
        p.setWrittenOffAt(Instant.now(clock));
        p.setWrittenOffBy(actor.name());
        p.setWriteOffReason(reason.trim());
        accounts.saveAndFlush(a);
        ledger.record(a, TransactionType.WRITE_OFF, amount, p.getId(), p.getSaleNumber(),
                "Bad debt written off on sale " + p.getSaleNumber() + ": " + reason.trim(), actor, p.getBranchId());
        events.writtenOff(p, a, reason.trim());
        if (a.getStatus() == CreditStatus.ACTIVE) {
            a.setStatus(CreditStatus.SUSPENDED);
            accounts.saveAndFlush(a);
            ledger.record(a, TransactionType.STATUS_CHANGE, CreditMath.ZERO, a.getId(), a.getAccountNumber(),
                    "Status ACTIVE -> SUSPENDED: bad debt written off", actor);
            events.account(EventTypes.CREDIT_ACCOUNT_SUSPENDED, a, "Overdue balance");
        }
        events.balanceUpdated(a);
        return p;
    }

    private static BigDecimal[] zeros() {
        BigDecimal[] a = new BigDecimal[5];
        java.util.Arrays.fill(a, CreditMath.ZERO);
        return a;
    }

    private static ReceivableAgingRow row(UUID accountId, UUID customerId, String name, BigDecimal[] v, int count) {
        BigDecimal total = CreditMath.ZERO;
        for (BigDecimal x : v) {
            total = total.add(x);
        }
        return new ReceivableAgingRow(accountId, customerId, name, v[0], v[1], v[2], v[3], v[4],
                CreditMath.money(total), count);
    }
}
