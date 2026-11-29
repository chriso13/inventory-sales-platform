package com.isp.credit.service;

import com.isp.common.web.BusinessException;
import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditMath;
import com.isp.credit.domain.CreditMath.Allocation;
import com.isp.credit.domain.CreditMath.Open;
import com.isp.credit.domain.CreditPayment;
import com.isp.credit.domain.CreditPurchase;
import com.isp.credit.domain.CreditStatus;
import com.isp.credit.domain.PaymentMethod;
import com.isp.credit.domain.PaymentStatus;
import com.isp.credit.domain.PurchaseStatus;
import com.isp.credit.domain.TransactionType;
import com.isp.credit.gateway.CardGateway;
import com.isp.credit.repo.CreditAccountRepository;
import com.isp.credit.repo.CreditAllocationRepository;
import com.isp.credit.repo.CreditPaymentRepository;
import com.isp.credit.repo.CreditPurchaseRepository;
import com.isp.messaging.EventTypes;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.Year;
import java.util.List;
import java.util.UUID;

/**
 * Repayments, in full or by installments. Rules: a repayment can never be more than what is owed (counting
 * repayments still waiting for confirmation); only a SUCCEEDED repayment changes the balance and restores credit;
 * it clears the oldest purchase first; a failed one changes nothing.
 */
@Service
public class CreditPaymentService {

    private final CreditAccountRepository accounts;
    private final CreditPaymentRepository payments;
    private final CreditPurchaseRepository purchases;
    private final CreditAllocationRepository allocations;
    private final CardGateway gateway;
    private final Ledger ledger;
    private final CreditEvents events;
    private final JdbcTemplate jdbc;

    public CreditPaymentService(CreditAccountRepository accounts, CreditPaymentRepository payments,
                                CreditPurchaseRepository purchases, CreditAllocationRepository allocations,
                                CardGateway gateway, Ledger ledger, CreditEvents events, JdbcTemplate jdbc) {
        this.accounts = accounts;
        this.payments = payments;
        this.purchases = purchases;
        this.allocations = allocations;
        this.gateway = gateway;
        this.ledger = ledger;
        this.events = events;
        this.jdbc = jdbc;
    }

    /** What the caller asks for: either a full payment (amount ignored) or an installment of {@code amount}. */
    public record Command(UUID accountId, BigDecimal amount, boolean full, PaymentMethod method, String checkNumber,
                          String checkBank, String idempotencyKey, UUID branchId) { }

    @Transactional
    public CreditPayment create(Command c, Actor actor) {
        if (c.idempotencyKey() != null && !c.idempotencyKey().isBlank()) {
            var existing = payments.findByIdempotencyKey(c.idempotencyKey());
            if (existing.isPresent()) {
                return existing.get();                                   // retried request: same payment
            }
        }
        CreditAccount a = accounts.lockById(c.accountId())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.credit_account_not_found"));
        if (a.getStatus() == CreditStatus.CLOSED) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.credit_account_closed");
        }
        if (a.getOutstanding().signum() == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.nothing_owed");
        }
        BigDecimal payable = a.getOutstanding().subtract(payments.pendingTotal(a.getId()));
        if (payable.signum() <= 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.payment_in_progress");
        }
        BigDecimal amount;
        if (c.full()) {
            amount = CreditMath.money(payable);
        } else {
            if (c.amount() == null || c.amount().signum() <= 0) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.amount_required");
            }
            amount = CreditMath.money(c.amount());
            if (amount.compareTo(payable) > 0) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.payment_exceeds_balance", payable.toPlainString());
            }
        }

        CreditPayment p = new CreditPayment();
        p.setAccountId(a.getId());
        p.setCustomerId(a.getCustomerId());
        p.setBranchId(c.branchId());
        p.setAmount(amount);
        p.setMethod(c.method());
        p.setFullPayment(c.full());
        p.setIdempotencyKey(c.idempotencyKey() == null || c.idempotencyKey().isBlank() ? null : c.idempotencyKey());
        p.setCreatedBy(actor.id());
        p.setCreatedByName(actor.name());
        long n = jdbc.queryForObject("select nextval('credit_payment_seq')", Long.class);
        p.setReference(String.format("CP-%d-%06d", Year.now().getValue(), n));

        switch (c.method()) {
            case CASH -> { /* money is in the drawer: applied below */ }
            case CHECK -> {
                if (blank(c.checkNumber()) || blank(c.checkBank())) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST, "error.check_details_required");
                }
                if (payments.liveCheckExists(c.checkBank().trim(), c.checkNumber().trim())) {
                    throw new BusinessException(HttpStatus.CONFLICT, "error.check_duplicate");
                }
                p.setCheckNumber(c.checkNumber().trim());
                p.setCheckBank(c.checkBank().trim());
            }
            case CREDIT_CARD, DEBIT_CARD -> p.setCardIntentId(gateway.createIntent(p.getId(),
                    amount.movePointRight(2).longValueExact(), "Credit repayment " + a.getAccountNumber()));
        }

        // save() returns the managed copy (the id is assigned by us, so Spring Data merges): keep working on that one
        p.setStatus(PaymentStatus.PENDING);                              // changes nothing until it is confirmed
        p = payments.saveAndFlush(p);
        if (c.method() == PaymentMethod.CASH) {
            apply(a, p, actor);                                          // cash is in the drawer: applied now
        }
        return p;
    }

    /** The check cleared the bank. */
    @Transactional
    public CreditPayment clearCheck(UUID paymentId, Actor actor) {
        return settle(paymentId, java.util.Set.of(PaymentMethod.CHECK), true, null, actor);
    }

    /** The check came back unpaid: nothing is restored. */
    @Transactional
    public CreditPayment bounceCheck(UUID paymentId, String reason, Actor actor) {
        return settle(paymentId, java.util.Set.of(PaymentMethod.CHECK), false, reason, actor);
    }

    /** The card payment was confirmed (success) or declined (failure). */
    @Transactional
    public CreditPayment settleCard(UUID paymentId, boolean success, String failureReason, Actor actor) {
        return settle(paymentId, java.util.Set.of(PaymentMethod.CREDIT_CARD, PaymentMethod.DEBIT_CARD), success, failureReason, actor);
    }

    private CreditPayment settle(UUID paymentId, java.util.Set<PaymentMethod> expected, boolean success, String reason, Actor actor) {
        UUID accountId = payments.accountIdOf(paymentId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.credit_payment_not_found"));
        CreditAccount a = accounts.lockById(accountId).orElseThrow();    // lock first, then read the payment
        CreditPayment p = payments.findById(paymentId).orElseThrow();
        if (!expected.contains(p.getMethod()) || p.getStatus() != PaymentStatus.PENDING) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.invalid_payment_state", p.getStatus().name());
        }
        if (success) {
            if (p.getAmount().compareTo(a.getOutstanding()) > 0) {       // cannot happen; a stop against bad data
                throw new BusinessException(HttpStatus.CONFLICT, "error.payment_exceeds_balance",
                        a.getOutstanding().toPlainString());
            }
            apply(a, p, actor);
        } else {
            p.setStatus(PaymentStatus.FAILED);
            p.setFailureReason(blank(reason) ? "Payment not received" : reason.trim());
            p.setCompletedAt(Instant.now());
            ledger.record(a, TransactionType.PAYMENT_FAILED, p.getAmount(), p.getId(), p.getReference(),
                    "Repayment " + p.getReference() + " failed: " + p.getFailureReason(), actor, p.getBranchId());
            events.payment(EventTypes.CREDIT_PAYMENT_FAILED, p, a);
        }
        return p;
    }

    /** The only place where a repayment changes a balance. The account row is already locked. */
    private void apply(CreditAccount a, CreditPayment p, Actor actor) {
        List<CreditPurchase> open = purchases.openForAccount(a.getId());
        List<Allocation> parts = CreditMath.allocate(
                open.stream().map(x -> new Open(x.getId(), x.getRemaining())).toList(), p.getAmount());
        for (Allocation part : parts) {
            CreditPurchase target = open.stream().filter(x -> x.getId().equals(part.purchaseId())).findFirst().orElseThrow();
            target.setRemaining(part.remainingAfter());
            if (part.remainingAfter().signum() == 0) {
                target.setStatus(PurchaseStatus.PAID);
            }
        }
        payments.saveAndFlush(p);                                         // allocations reference the payment row
        for (Allocation part : parts) {
            allocations.add(p.getId(), part.purchaseId(), part.amount());
        }
        a.addRepayment(p.getAmount());
        events.refreshAlertLevel(a);
        accounts.saveAndFlush(a);
        p.setStatus(PaymentStatus.SUCCEEDED);
        p.setCompletedAt(Instant.now());
        p.setRemainingAfter(a.getOutstanding());
        ledger.record(a, TransactionType.REPAYMENT, p.getAmount(), p.getId(), p.getReference(),
                (p.isFullPayment() ? "Full repayment " : "Repayment ") + p.getReference() + " by " + p.getMethod(), actor,
                p.getBranchId());
        events.payment(EventTypes.CREDIT_PAYMENT_RECEIVED, p, a);
        events.balanceUpdated(a);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
