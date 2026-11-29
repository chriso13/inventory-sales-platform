package com.isp.payment.service;

import com.isp.common.web.BusinessException;
import com.isp.messaging.audit.AuditEvent;
import com.isp.payment.audit.Auditor;
import com.isp.payment.domain.Payment;
import com.isp.payment.domain.PaymentMethod;
import com.isp.payment.domain.PaymentStatus;
import com.isp.payment.domain.Refund;
import com.isp.payment.domain.SaleAccount;
import com.isp.payment.gateway.CardGateway;
import com.isp.payment.gateway.CardGateway.Intent;
import com.isp.payment.gateway.GatewayException;
import com.isp.payment.repo.PaymentRepository;
import com.isp.payment.repo.RefundRepository;
import com.isp.payment.repo.SaleAccountRepository;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.PaymentAwaitingClearance;
import com.isp.messaging.events.Contracts.PaymentCompleted;
import com.isp.messaging.events.Contracts.PaymentStatusChanged;
import com.isp.messaging.events.Contracts.RefundCompleted;
import com.isp.messaging.events.Contracts.RefundFailed;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * All payment rules. Every operation first takes a row lock on the sale's account, so two cashiers (or a webhook
 * and a cashier) can never overpay a sale or complete it twice.
 *
 * Sale outcome sent to sales-service: when received + awaiting-clearance money covers the total, it gets
 * PaymentAwaitingClearance (a check is still out) or PaymentCompleted (everything received), each at most once.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    /** Sales created before branches existed (or events from an older sales-service) belong to the Main Branch. */
    private static final UUID MAIN_BRANCH = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    public record PaymentResult(Payment payment, String clientSecret) { }

    private final SaleAccountRepository accounts;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final OutboxService outbox;
    private final CardGateway gateway;
    private final EntityManager em;
    private final Auditor auditor;

    public PaymentService(SaleAccountRepository accounts, PaymentRepository payments, RefundRepository refunds,
                          OutboxService outbox, CardGateway gateway, EntityManager em, Auditor auditor) {
        this.accounts = accounts;
        this.payments = payments;
        this.refunds = refunds;
        this.outbox = outbox;
        this.gateway = gateway;
        this.em = em;
        this.auditor = auditor;
    }

    // ------------------------------------------------------------------ account lifecycle (from sales events)
    @Transactional
    public void openAccount(UUID saleId, String saleNumber, UUID customerId, BigDecimal total, UUID branchId) {
        if (!accounts.existsById(saleId)) {
            accounts.save(new SaleAccount(saleId, saleNumber, customerId, total,
                    branchId != null ? branchId : MAIN_BRANCH));
        }
    }

    /** Sale cancelled or expired: stop open card payments and give back money already received. */
    @Transactional
    public void closeAccount(UUID saleId, String reason) {
        SaleAccount acc = accounts.lockBySaleId(saleId).orElse(null);
        if (acc == null || !acc.isOpen()) {
            return;
        }
        acc.setState("CLOSED");
        for (Payment p : payments.findBySaleIdOrderByCreatedAt(saleId)) {
            switch (p.getStatus()) {
                case PENDING -> {
                    try {
                        gateway.cancel(p.getCardIntentId());
                    } catch (GatewayException e) {
                        log.warn("Could not cancel intent {}: {}", p.getCardIntentId(), e.getMessage());
                    }
                    setStatus(p, PaymentStatus.CANCELLED);
                }
                case AWAITING_CLEARANCE -> setStatus(p, PaymentStatus.CANCELLED);
                case SUCCEEDED, PARTIALLY_REFUNDED ->
                        refundPayment(p, p.refundable(), reason, null, "system", "cancel-" + p.getId());
                default -> { }
            }
        }
    }

    // ------------------------------------------------------------------ taking payments
    @Transactional
    public PaymentResult create(UUID saleId, PaymentMethod method, BigDecimal requestedAmount, BigDecimal cashTendered,
                                String checkNumber, String checkBank, String checkPayer, String idempotencyKey,
                                String userId, String userName) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = payments.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                return new PaymentResult(existing.get(), null);          // retried request: same payment
            }
        }
        SaleAccount acc = accounts.lockBySaleId(saleId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.sale_account_not_found"));
        if (!acc.isOpen()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.account_closed");
        }
        BigDecimal amount = requestedAmount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal remaining = remaining(acc);
        if (amount.compareTo(remaining) > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.overpayment", remaining.toPlainString());
        }

        Payment p = new Payment();
        p.setSaleId(saleId);
        p.setBranchId(acc.getBranchId());
        p.setMethod(method);
        p.setAmount(amount);
        p.setIdempotencyKey(idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey);
        p.setCreatedBy(userId);
        p.setCreatedByName(userName);
        String clientSecret = null;

        switch (method) {
            case CASH -> {
                BigDecimal tendered = cashTendered == null ? amount : cashTendered.setScale(2, RoundingMode.HALF_UP);
                if (tendered.compareTo(amount) < 0) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST, "error.cash_insufficient");
                }
                UUID shift = openShiftOf(userId, acc.getBranchId());
                if (shift == null && shiftRequired()) {
                    throw new BusinessException(HttpStatus.CONFLICT, "error.shift_required");
                }
                p.setShiftId(shift);
                p.setCashTendered(tendered);
                p.setCashChange(tendered.subtract(amount));
                p.setStatus(PaymentStatus.SUCCEEDED);
                p.setCompletedAt(Instant.now());
            }
            case CHECK -> {
                if (blank(checkNumber) || blank(checkBank)) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST, "error.check_details_required");
                }
                if (payments.liveCheckExists(checkBank.trim(), checkNumber.trim())) {
                    throw new BusinessException(HttpStatus.CONFLICT, "error.check_duplicate");
                }
                p.setCheckNumber(checkNumber.trim());
                p.setCheckBank(checkBank.trim());
                p.setCheckPayer(blank(checkPayer) ? null : checkPayer.trim());
                p.setStatus(PaymentStatus.AWAITING_CLEARANCE);
            }
            case CREDIT_CARD, DEBIT_CARD -> {
                Intent intent;
                try {
                    intent = gateway.createIntent(p.getId(), cents(amount), "Sale " + acc.getSaleNumber(),
                            Map.of("saleId", saleId.toString(), "saleNumber", acc.getSaleNumber(),
                                    "paymentId", p.getId().toString(), "chosenMethod", method.name()));
                } catch (GatewayException e) {
                    log.error("Card processor error creating payment: {}", e.getMessage());
                    auditor.saveSeparately(auditor.line("PAYMENT", "PAYMENT_GATEWAY_ERROR")
                            .entity("PAYMENT", p.getId(), method.name() + " " + amount)
                            .branch(acc.getBranchId()).correlation(saleId.toString()).outcome(AuditEvent.FAILURE)
                            .summary("Card processor unavailable: payment of " + amount + " not taken")
                            .reason(e.getMessage()));
                    throw new BusinessException(HttpStatus.BAD_GATEWAY, "error.gateway_unavailable");
                }
                p.setCardIntentId(intent.id());
                p.setStatus(PaymentStatus.PENDING);
                clientSecret = intent.clientSecret();
            }
        }
        payments.saveAndFlush(p);
        publishStatus(p);
        evaluate(acc, p);
        return new PaymentResult(p, clientSecret);
    }

    /** A cashier confirms the bank cleared the check. */
    @Transactional
    public Payment clearCheck(UUID paymentId) {
        Payment p = lockPayment(paymentId);
        requireStatus(p, PaymentStatus.AWAITING_CLEARANCE);
        p.setStatus(PaymentStatus.SUCCEEDED);
        p.setCompletedAt(Instant.now());
        publishStatus(p);
        evaluate(account(p.getSaleId()), p);
        return p;
    }

    /** The check came back unpaid: the balance is due again and can be collected with another payment. */
    @Transactional
    public Payment bounceCheck(UUID paymentId, String reason) {
        Payment p = lockPayment(paymentId);
        requireStatus(p, PaymentStatus.AWAITING_CLEARANCE);
        p.setStatus(PaymentStatus.BOUNCED);
        p.setFailureReason(reason);
        publishStatus(p);
        return p;
    }

    @Transactional
    public Payment cancel(UUID paymentId) {
        Payment p = lockPayment(paymentId);
        requireStatus(p, PaymentStatus.PENDING);
        try {
            gateway.cancel(p.getCardIntentId());
        } catch (GatewayException e) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "error.gateway_unavailable");
        }
        setStatus(p, PaymentStatus.CANCELLED);
        return p;
    }

    // ------------------------------------------------------------------ card results
    /** Pulls the truth from the processor. Used by the webhook and by the "sync" button; safe to repeat. */
    @Transactional
    public Payment syncCard(UUID paymentId) {
        Payment p = lockPayment(paymentId);
        if (!p.getMethod().isCard() || p.getCardIntentId() == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.invalid_payment_state", p.getMethod().name());
        }
        try {
            applyIntent(p, gateway.retrieve(p.getCardIntentId()));
        } catch (GatewayException e) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "error.gateway_unavailable");
        }
        return p;
    }

    @Transactional
    public void syncCardByIntent(String intentId) {
        payments.findByCardIntentId(intentId).ifPresent(p -> syncCard(p.getId()));
    }

    private void applyIntent(Payment p, Intent intent) {
        switch (intent.status()) {
            case "succeeded" -> {
                if (p.getStatus() == PaymentStatus.PENDING) {
                    p.setStatus(PaymentStatus.SUCCEEDED);
                    p.setCompletedAt(Instant.now());
                    p.setFailureReason(null);
                    p.setCardFunding(intent.funding());
                    // report what the card really was (credit or debit), even if the cashier picked the other
                    if ("debit".equals(intent.funding())) {
                        p.setMethod(PaymentMethod.DEBIT_CARD);
                    } else if ("credit".equals(intent.funding())) {
                        p.setMethod(PaymentMethod.CREDIT_CARD);
                    }
                    publishStatus(p);
                    evaluate(account(p.getSaleId()), p);
                }
            }
            case "canceled" -> {
                if (p.getStatus() == PaymentStatus.PENDING) {
                    setStatus(p, PaymentStatus.CANCELLED);
                }
            }
            default -> {
                if (intent.lastError() != null && p.getStatus() == PaymentStatus.PENDING) {
                    p.setFailureReason(intent.lastError());       // declined: customer may retry or the cashier cancels
                }
            }
        }
    }

    // ------------------------------------------------------------------ refunds
    @Transactional
    public Refund refund(UUID paymentId, BigDecimal amount, String reason, String userId) {
        Payment p = lockPayment(paymentId);
        Refund r = refundPayment(p, amount.setScale(2, RoundingMode.HALF_UP), reason, null, userId,
                "manual-" + UUID.randomUUID());
        return r;
    }

    /**
     * Refund requested by a sales return: spread over the payments of the sale, most recent first.
     * Replies with RefundCompleted, or RefundFailed when the sale has less refundable money than requested.
     */
    @Transactional
    public void refundForReturn(UUID saleId, UUID returnId, BigDecimal amount, String reason) {
        if (refunds.existsByReturnId(returnId)) {
            return;                                                  // duplicate command
        }
        accounts.lockBySaleId(saleId);
        List<Payment> candidates = new ArrayList<>(payments.findBySaleIdOrderByCreatedAt(saleId).stream()
                .filter(p -> PaymentStatus.REFUNDABLE.contains(p.getStatus())).toList());
        Collections.reverse(candidates);
        BigDecimal available = candidates.stream().map(Payment::refundable).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (available.compareTo(amount) < 0) {
            outbox.publish(EventTopics.PAYMENT, saleId.toString(), EventTypes.REFUND_FAILED,
                    new RefundFailed(saleId, returnId, "Only " + available + " is refundable on this sale"));
            var failed = auditor.line("PAYMENT", "REFUND_FAILED").entity("RETURN", returnId, null)
                    .correlation(saleId.toString()).outcome(AuditEvent.FAILURE)
                    .summary("Refund of " + amount + " refused: only " + available + " is refundable")
                    .reason(reason);
            accounts.findById(saleId).ifPresent(a -> failed.branch(a.getBranchId()));
            auditor.save(failed);
            return;
        }
        BigDecimal left = amount;
        for (Payment p : candidates) {
            if (left.signum() == 0) {
                break;
            }
            BigDecimal part = left.min(p.refundable());
            // deterministic key: a retry after a crash cannot refund the card twice
            refundPayment(p, part, reason, returnId, "system", "return-" + returnId + "-" + p.getId());
            left = left.subtract(part);
        }
        outbox.publish(EventTopics.PAYMENT, saleId.toString(), EventTypes.REFUND_COMPLETED,
                new RefundCompleted(saleId, returnId, amount));
    }

    private Refund refundPayment(Payment p, BigDecimal amount, String reason, UUID returnId, String userId,
                                 String gatewayKey) {
        if (!PaymentStatus.REFUNDABLE.contains(p.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.payment_not_refundable");
        }
        if (amount.signum() <= 0 || amount.compareTo(p.refundable()) > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.refund_too_high", p.refundable().toPlainString());
        }
        Refund r = new Refund();
        r.setPaymentId(p.getId());
        r.setSaleId(p.getSaleId());
        r.setBranchId(p.getBranchId());
        r.setReturnId(returnId);
        r.setAmount(amount);
        r.setReason(reason);
        r.setCreatedBy(userId);
        if (p.getMethod() == PaymentMethod.CASH) {
            r.setShiftId(refundShift(p, userId));
        }
        if (p.getMethod().isCard()) {
            try {
                r.setGatewayRefundId(gateway.refund(p.getCardIntentId(), cents(amount), gatewayKey));
            } catch (GatewayException e) {
                log.error("Card refund failed for payment {}: {}", p.getId(), e.getMessage());
                auditor.saveSeparately(auditor.line("PAYMENT", "REFUND_GATEWAY_ERROR")
                        .entity("PAYMENT", p.getId(), p.getMethod().name() + " " + p.getAmount())
                        .branch(p.getBranchId()).correlation(p.getSaleId().toString()).outcome(AuditEvent.FAILURE)
                        .summary("Card processor unavailable: refund of " + amount + " not made")
                        .reason(e.getMessage()));
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "error.gateway_unavailable");
            }
        }                                  // cash and checks are handed back by the cashier; the record is the proof
        refunds.save(r);
        p.setRefundedAmount(p.getRefundedAmount().add(amount));
        p.setStatus(p.refundable().signum() == 0 ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);
        publishStatus(p);
        auditor.save(auditor.line("PAYMENT", "REFUND").entity("PAYMENT", p.getId(), p.getMethod().name() + " " + p.getAmount())
                .branch(p.getBranchId()).correlation(p.getSaleId().toString())
                .summary("Refund of " + amount + " on a " + p.getMethod().name() + " payment")
                .reason(reason)
                .after(Auditor.map("refunded", amount, "totalRefunded", p.getRefundedAmount(),
                        "paymentStatus", p.getStatus().name(), "forReturn", returnId != null)));
        return r;
    }

    // ------------------------------------------------------------------ cash register
    private boolean shiftRequired() {
        List<?> rows = em.createNativeQuery("select require_shift_for_cash from register_settings where id = 1")
                .getResultList();
        return !rows.isEmpty() && Boolean.TRUE.equals(rows.get(0));
    }

    /** The shift this cashier has open in this branch, or null. */
    private UUID openShiftOf(String userId, UUID branchId) {
        if (userId == null) {
            return null;
        }
        List<?> rows = em.createNativeQuery("select id from register_shifts where opened_by = ?1 and branch_id = ?2 "
                        + "and status = 'OPEN'", UUID.class).setParameter(1, userId).setParameter(2, branchId)
                .getResultList();
        return rows.isEmpty() ? null : (UUID) rows.get(0);
    }

    /**
     * Cash handed back counts on: the cashier's own open shift, else the shift that took the money if it is still
     * open, else the only open shift of the branch. If none applies it is not tied to a shift.
     */
    private UUID refundShift(Payment p, String userId) {
        UUID own = openShiftOf(userId, p.getBranchId());
        if (own != null) {
            return own;
        }
        if (p.getShiftId() != null && !em.createNativeQuery("select id from register_shifts where id = ?1 "
                + "and status = 'OPEN'", UUID.class).setParameter(1, p.getShiftId()).getResultList().isEmpty()) {
            return p.getShiftId();
        }
        List<?> open = em.createNativeQuery("select id from register_shifts where branch_id = ?1 and status = 'OPEN'",
                UUID.class).setParameter(1, p.getBranchId()).getResultList();
        return open.size() == 1 ? (UUID) open.get(0) : null;
    }

    // ------------------------------------------------------------------ reads
    @Transactional(readOnly = true)
    public Payment get(UUID id) {
        return payments.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.payment_not_found"));
    }

    public record AccountView(SaleAccount account, List<Payment> payments, List<Refund> refunds, BigDecimal received,
                              BigDecimal awaitingClearance, BigDecimal pending, BigDecimal remaining) { }

    @Transactional(readOnly = true)
    public AccountView accountView(UUID saleId) {
        SaleAccount acc = accounts.findById(saleId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.sale_account_not_found"));
        List<Payment> list = payments.findBySaleIdOrderByCreatedAt(saleId);
        return new AccountView(acc, list, refunds.findBySaleIdOrderByCreatedAt(saleId),
                sum(list, PaymentStatus.RECEIVED), sum(list, java.util.Set.of(PaymentStatus.AWAITING_CLEARANCE)),
                sum(list, java.util.Set.of(PaymentStatus.PENDING)), remaining(acc));
    }

    // ------------------------------------------------------------------ branch checks (used by the controller)
    /** A payment may only be seen or changed from the branch of its sale; null = head office in All branches (reads). */
    @Transactional(readOnly = true)
    public void assertPaymentInBranch(UUID paymentId, UUID branchFilter) {
        Payment p = get(paymentId);
        if (branchFilter != null && !branchFilter.equals(p.getBranchId())) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.payment_not_found");
        }
    }

    @Transactional(readOnly = true)
    public void assertSaleInBranch(UUID saleId, UUID branchFilter) {
        SaleAccount acc = accounts.findById(saleId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.sale_account_not_found"));
        if (branchFilter != null && !branchFilter.equals(acc.getBranchId())) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.sale_account_not_found");
        }
    }

    // ------------------------------------------------------------------ internals
    /** Decides whether the sale is now covered, and tells sales-service (once). */
    private void evaluate(SaleAccount acc, Payment trigger) {
        List<Payment> list = payments.findBySaleIdOrderByCreatedAt(acc.getSaleId());
        BigDecimal received = sum(list, PaymentStatus.RECEIVED);
        BigDecimal awaiting = sum(list, java.util.Set.of(PaymentStatus.AWAITING_CLEARANCE));
        if (received.add(awaiting).compareTo(acc.getTotal()) < 0) {
            return;
        }
        long tenders = list.stream().filter(p -> PaymentStatus.RECEIVED.contains(p.getStatus())
                || p.getStatus() == PaymentStatus.AWAITING_CLEARANCE).count();
        String method = tenders > 1 ? "SPLIT" : trigger.getMethod().name();
        if (awaiting.signum() == 0) {
            if (!"COMPLETED".equals(acc.getNotified())) {
                acc.setNotified("COMPLETED");
                acc.setState("CLOSED");
                outbox.publish(EventTopics.PAYMENT, acc.getSaleId().toString(), EventTypes.PAYMENT_COMPLETED,
                        new PaymentCompleted(acc.getSaleId(), trigger.getId(), method, acc.getTotal()));
            }
        } else if ("NONE".equals(acc.getNotified())) {
            acc.setNotified("AWAITING_CLEARANCE");
            outbox.publish(EventTopics.PAYMENT, acc.getSaleId().toString(), EventTypes.PAYMENT_AWAITING_CLEARANCE,
                    new PaymentAwaitingClearance(acc.getSaleId(), trigger.getId(), method, acc.getTotal()));
        }
    }

    private BigDecimal remaining(SaleAccount acc) {
        List<Payment> list = payments.findBySaleIdOrderByCreatedAt(acc.getSaleId());
        return acc.getTotal().subtract(sum(list, PaymentStatus.COUNTED));
    }

    private static BigDecimal sum(List<Payment> list, java.util.Set<PaymentStatus> statuses) {
        return list.stream().filter(p -> statuses.contains(p.getStatus())).map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Payment lockPayment(UUID id) {
        Payment p = payments.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.payment_not_found"));
        accounts.lockBySaleId(p.getSaleId());
        em.refresh(p);                    // re-read after the lock: another transaction may have changed it
        return p;
    }

    private SaleAccount account(UUID saleId) {
        return accounts.findById(saleId).orElseThrow();
    }

    private void setStatus(Payment p, PaymentStatus status) {
        p.setStatus(status);
        publishStatus(p);
    }

    private void requireStatus(Payment p, PaymentStatus expected) {
        if (p.getStatus() != expected) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.invalid_payment_state", p.getStatus().name());
        }
    }

    private void publishStatus(Payment p) {
        outbox.publish(EventTopics.PAYMENT, p.getSaleId().toString(), EventTypes.PAYMENT_STATUS_CHANGED,
                new PaymentStatusChanged(p.getId(), p.getSaleId(), p.getMethod().name(), p.getStatus().name(),
                        p.getAmount(), Instant.now(), p.getBranchId()));
        // one audit line for every change of a payment: taken, confirmed, cancelled, bounced, refunded
        auditor.save(auditor.line("PAYMENT", "PAYMENT_" + p.getStatus().name())
                .entity("PAYMENT", p.getId(), p.getMethod().name() + " " + p.getAmount())
                .branch(p.getBranchId()).correlation(p.getSaleId().toString())
                .outcome(p.getStatus() == PaymentStatus.BOUNCED ? AuditEvent.FAILURE : AuditEvent.SUCCESS)
                .summary(p.getMethod().name() + " payment of " + p.getAmount() + " is now " + p.getStatus().name())
                .reason(p.getStatus() == PaymentStatus.BOUNCED ? p.getFailureReason() : null)
                .after(Auditor.map("status", p.getStatus().name(), "method", p.getMethod().name(),
                        "amount", p.getAmount())));
    }

    private static long cents(BigDecimal amount) {
        return amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
