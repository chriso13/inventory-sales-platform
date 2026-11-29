package com.isp.credit.service;

import com.isp.common.web.BusinessException;
import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditMath;
import com.isp.credit.domain.CreditStatus;
import com.isp.credit.domain.CustomerRef;
import com.isp.credit.domain.TransactionType;
import com.isp.credit.repo.CreditAccountRepository;
import com.isp.messaging.EventTypes;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** Opening accounts, changing limits and status. Every change takes the account row lock and writes the ledger. */
@Service
public class CreditAccountService {

    private final CreditAccountRepository accounts;
    private final CustomerDirectory customers;
    private final Ledger ledger;
    private final CreditEvents events;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public CreditAccountService(CreditAccountRepository accounts, CustomerDirectory customers, Ledger ledger,
                                CreditEvents events, JdbcTemplate jdbc, Clock clock) {
        this.accounts = accounts;
        this.customers = customers;
        this.ledger = ledger;
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public CreditAccount create(UUID customerId, BigDecimal limit, LocalDate expiresOn, String notes, Actor actor) {
        CustomerRef customer = customers.find(customerId).filter(CustomerRef::isActive)
                .orElseThrow(() -> new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "error.customer_unavailable"));
        if (accounts.existsByCustomerId(customerId)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.credit_account_exists");
        }
        if (expiresOn != null && expiresOn.isBefore(LocalDate.now(clock))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.expiry_in_past");
        }
        long n = jdbc.queryForObject("select nextval('credit_account_seq')", Long.class);
        CreditAccount a = new CreditAccount();
        a.setAccountNumber(String.format("CA-%06d", n));
        a.setCustomerId(customer.getCustomerId());
        a.setCreditLimit(CreditMath.money(limit));
        a.setExpiresOn(expiresOn);
        a.setApprovedBy(actor.name());
        a.setNotes(blankToNull(notes));
        try {
            a = accounts.saveAndFlush(a);
        } catch (DataIntegrityViolationException e) {                   // two people opened it at the same moment
            throw new BusinessException(HttpStatus.CONFLICT, "error.credit_account_exists");
        }
        ledger.record(a, TransactionType.ACCOUNT_OPENED, a.getCreditLimit(), a.getId(), a.getAccountNumber(),
                "Credit account opened, limit " + a.getCreditLimit(), actor);
        events.account(EventTypes.CREDIT_ACCOUNT_CREATED, a, null);
        return a;
    }

    /** Raise or lower the limit (never below what is already owed) and set or clear the expiry date. */
    @Transactional
    public CreditAccount changeLimit(UUID accountId, BigDecimal newLimit, LocalDate expiresOn, String reason,
                                     Actor actor) {
        CreditAccount a = lock(accountId);
        if (a.getStatus() == CreditStatus.CLOSED) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.credit_account_closed");
        }
        BigDecimal limit = CreditMath.money(newLimit);
        if (limit.compareTo(a.getOutstanding()) < 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.limit_below_balance",
                    a.getOutstanding().toPlainString());
        }
        if (limit.compareTo(a.getCreditLimit()) == 0 && Objects.equals(expiresOn, a.getExpiresOn())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.limit_unchanged");
        }
        if (expiresOn != null && expiresOn.isBefore(LocalDate.now(clock))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.expiry_in_past");
        }
        BigDecimal old = a.getCreditLimit();
        a.setCreditLimit(limit);
        a.setExpiresOn(expiresOn);
        events.refreshAlertLevel(a);
        accounts.saveAndFlush(a);
        ledger.record(a, TransactionType.LIMIT_CHANGE, limit, a.getId(), a.getAccountNumber(),
                "Limit changed from " + old + " to " + limit + (blank(reason) ? "" : ": " + reason.trim()), actor);
        events.account(EventTypes.CREDIT_LIMIT_UPDATED, a, reason);
        events.balanceUpdated(a);
        return a;
    }

    /** ACTIVE <-> SUSPENDED, and ACTIVE/SUSPENDED -> CLOSED (only when nothing is owed). */
    @Transactional
    public CreditAccount changeStatus(UUID accountId, CreditStatus target, String reason, Actor actor) {
        CreditAccount a = lock(accountId);
        CreditStatus from = a.getStatus();
        boolean allowed = switch (target) {
            case SUSPENDED -> from == CreditStatus.ACTIVE;
            case ACTIVE -> from == CreditStatus.SUSPENDED;
            case CLOSED -> from != CreditStatus.CLOSED;
        };
        if (!allowed) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.invalid_status_change", from.name(), target.name());
        }
        if (target != CreditStatus.ACTIVE && blank(reason)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.reason_required");
        }
        if (target == CreditStatus.CLOSED && a.getOutstanding().signum() > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.close_with_balance",
                    a.getOutstanding().toPlainString());
        }
        a.setStatus(target);
        accounts.saveAndFlush(a);
        ledger.record(a, TransactionType.STATUS_CHANGE, CreditMath.ZERO, a.getId(), a.getAccountNumber(),
                "Status " + from + " -> " + target + (blank(reason) ? "" : ": " + reason.trim()), actor);
        String type = switch (target) {
            case SUSPENDED -> EventTypes.CREDIT_ACCOUNT_SUSPENDED;
            case ACTIVE -> EventTypes.CREDIT_ACCOUNT_REACTIVATED;
            case CLOSED -> EventTypes.CREDIT_ACCOUNT_CLOSED;
        };
        events.account(type, a, reason);
        return a;
    }

    private CreditAccount lock(UUID accountId) {
        return accounts.lockById(accountId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.credit_account_not_found"));
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return blank(s) ? null : s.trim();
    }
}
