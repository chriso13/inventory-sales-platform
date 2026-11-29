package com.isp.credit.service;

import com.isp.credit.audit.Auditor;
import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditMath;
import com.isp.credit.domain.CreditPayment;
import com.isp.credit.domain.CreditPurchase;
import com.isp.credit.domain.CreditSaleRef;
import com.isp.credit.domain.CustomerRef;
import com.isp.credit.repo.CustomerRefRepository;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.audit.AuditEvent;
import com.isp.messaging.events.Contracts.CreditAccountEvent;
import com.isp.messaging.events.Contracts.CreditLimitAlert;
import com.isp.messaging.events.Contracts.CreditPaymentEvent;
import com.isp.messaging.events.Contracts.CreditPaymentReminder;
import com.isp.messaging.events.Contracts.CreditPurchaseEvent;
import com.isp.messaging.events.Contracts.PaymentCompleted;
import com.isp.messaging.events.Contracts.RefundCompleted;
import com.isp.messaging.events.Contracts.RefundFailed;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Builds and publishes (through the outbox) every event of this service. Call inside a transaction. */
@Component
public class CreditEvents {

    private final OutboxService outbox;
    private final CustomerRefRepository customers;
    private final Auditor auditor;

    public CreditEvents(OutboxService outbox, CustomerRefRepository customers, Auditor auditor) {
        this.outbox = outbox;
        this.customers = customers;
        this.auditor = auditor;
    }

    private String name(UUID customerId) {
        return customers.findById(customerId).map(CustomerRef::getDisplayName).orElse("Customer");
    }

    /** credit.account.created / credit.limit.updated / credit.balance.updated / credit.account.suspended ... */
    public void account(String type, CreditAccount a, String reason) {
        outbox.publish(EventTopics.CREDIT, a.getId().toString(), type,
                new CreditAccountEvent(a.getId(), a.getAccountNumber(), a.getCustomerId(), name(a.getCustomerId()),
                        a.getCreditLimit(), a.getOutstanding(), a.available(), a.getStatus().name(), reason,
                        Instant.now()));
        if (!EventTypes.CREDIT_BALANCE_UPDATED.equals(type)) {          // balance changes are audited by what caused them
            String action = type.replace("credit.", "").replace('.', '_').toUpperCase();
            auditor.save(auditor.line("CREDIT", action).entity("CREDIT_ACCOUNT", a.getId(), a.getAccountNumber())
                    .summary("Credit account " + a.getAccountNumber() + " (" + name(a.getCustomerId()) + "): "
                            + action.toLowerCase().replace('_', ' '))
                    .reason(reason)
                    .after(Auditor.map("limit", a.getCreditLimit(), "outstanding", a.getOutstanding(),
                            "status", a.getStatus().name())));
        }
    }

    public void balanceUpdated(CreditAccount a) {
        account(EventTypes.CREDIT_BALANCE_UPDATED, a, null);
    }

    public void purchaseApproved(CreditPurchase p, CreditAccount a) {
        outbox.publish(EventTopics.CREDIT, a.getId().toString(), EventTypes.CREDIT_PURCHASE_APPROVED,
                new CreditPurchaseEvent(p.getId(), p.getSaleId(), p.getSaleNumber(), a.getId(), a.getCustomerId(),
                        name(a.getCustomerId()), p.getAmount(), a.getOutstanding(), a.available(), p.getDueDate(),
                        null, Instant.now(), p.getBranchId()));
        // tells sales-service the sale is paid (on credit), exactly like a cash payment would
        outbox.publish(EventTopics.PAYMENT, p.getSaleId().toString(), EventTypes.PAYMENT_COMPLETED,
                new PaymentCompleted(p.getSaleId(), p.getId(), "CREDIT", p.getAmount()));
        auditor.save(auditor.line("CREDIT", "PURCHASE_APPROVED").entity("CREDIT_PURCHASE", p.getId(), p.getSaleNumber())
                .branch(p.getBranchId()).correlation(p.getSaleId().toString())
                .summary("Sale " + p.getSaleNumber() + " of " + p.getAmount() + " put on credit for " + name(a.getCustomerId()))
                .after(Auditor.map("amount", p.getAmount(), "outstanding", a.getOutstanding(),
                        "available", a.available(), "dueDate", String.valueOf(p.getDueDate()))));
    }

    /** accountOrNull: the customer may not even have an account. */
    public void purchaseRejected(CreditSaleRef sale, CreditAccount accountOrNull, String reason) {
        UUID customerId = sale.getCustomerId();
        outbox.publish(EventTopics.CREDIT, accountOrNull != null ? accountOrNull.getId().toString()
                        : sale.getSaleId().toString(), EventTypes.CREDIT_PURCHASE_REJECTED,
                new CreditPurchaseEvent(null, sale.getSaleId(), sale.getSaleNumber(),
                        accountOrNull == null ? null : accountOrNull.getId(), customerId,
                        customerId == null ? null : name(customerId), sale.getTotal(),
                        accountOrNull == null ? null : accountOrNull.getOutstanding(),
                        accountOrNull == null ? null : accountOrNull.available(), null, reason, Instant.now(),
                        sale.getBranchId()));
        auditor.save(auditor.line("CREDIT", "PURCHASE_REJECTED").entity("CREDIT_PURCHASE", sale.getSaleId(), sale.getSaleNumber())
                .branch(sale.getBranchId()).correlation(sale.getSaleId().toString()).outcome(AuditEvent.DENIED)
                .summary("Credit refused for sale " + sale.getSaleNumber() + " of " + sale.getTotal())
                .reason(reason));
    }

    /** type: credit.payment.received or credit.payment.failed */
    public void payment(String type, CreditPayment p, CreditAccount a) {
        outbox.publish(EventTopics.CREDIT, a.getId().toString(), type,
                new CreditPaymentEvent(p.getId(), p.getReference(), a.getId(), a.getCustomerId(),
                        name(a.getCustomerId()), p.getAmount(), p.getMethod().name(), p.getStatus().name(),
                        a.getOutstanding(), a.available(), p.getFailureReason(), Instant.now(), p.getBranchId()));
        boolean failed = EventTypes.CREDIT_PAYMENT_FAILED.equals(type);
        auditor.save(auditor.line("CREDIT", failed ? "PAYMENT_FAILED" : "PAYMENT_RECEIVED")
                .entity("CREDIT_PAYMENT", p.getId(), p.getReference()).branch(p.getBranchId())
                .outcome(failed ? AuditEvent.FAILURE : AuditEvent.SUCCESS)
                .summary((failed ? "Failed " : "Received ") + p.getMethod().name() + " payment of " + p.getAmount()
                        + " from " + name(a.getCustomerId()))
                .reason(failed ? p.getFailureReason() : null)
                .after(Auditor.map("amount", p.getAmount(), "method", p.getMethod().name(),
                        "status", p.getStatus().name(), "outstanding", a.getOutstanding())));
    }

    /** An overdue purchase was written off as a bad debt (reason in the event's reason field). */
    public void writtenOff(CreditPurchase p, CreditAccount a, String reason) {
        outbox.publish(EventTopics.CREDIT, a.getId().toString(), EventTypes.CREDIT_PURCHASE_WRITTEN_OFF,
                new CreditPurchaseEvent(p.getId(), p.getSaleId(), p.getSaleNumber(), a.getId(), a.getCustomerId(),
                        name(a.getCustomerId()), p.getWrittenOff(), a.getOutstanding(), a.available(), p.getDueDate(),
                        reason, Instant.now(), p.getBranchId()));
        auditor.save(auditor.line("CREDIT", "WRITE_OFF").entity("CREDIT_PURCHASE", p.getId(), p.getSaleNumber())
                .branch(p.getBranchId()).correlation(p.getSaleId().toString())
                .summary("Bad debt written off: " + p.getWrittenOff() + " on sale " + p.getSaleNumber()
                        + " (" + name(a.getCustomerId()) + ")")
                .reason(reason)
                .after(Auditor.map("writtenOff", p.getWrittenOff(), "outstanding", a.getOutstanding())));
    }

    public void reminder(CreditPurchase p, CreditAccount a, boolean overdue) {
        outbox.publish(EventTopics.CREDIT, a.getId().toString(), EventTypes.CREDIT_PAYMENT_REMINDER,
                new CreditPaymentReminder(a.getId(), a.getCustomerId(), name(a.getCustomerId()), p.getId(),
                        p.getSaleNumber(), p.getRemaining(), p.getDueDate(), overdue, Instant.now()));
    }

    /**
     * Keeps account.alertLevel in step with the balance. An alert (80% or 100% of the limit in use) is published
     * only when the level goes UP, so a customer sitting at 85% is not told again on every purchase.
     */
    public void refreshAlertLevel(CreditAccount a) {
        int level = CreditMath.alertLevel(a.getCreditLimit(), a.getOutstanding());
        if (level > a.getAlertLevel()) {
            outbox.publish(EventTopics.CREDIT, a.getId().toString(), EventTypes.CREDIT_LIMIT_ALERT,
                    new CreditLimitAlert(a.getId(), a.getAccountNumber(), a.getCustomerId(), name(a.getCustomerId()),
                            level, a.getCreditLimit(), a.getOutstanding(), a.available(), Instant.now()));
        }
        a.setAlertLevel(level);
    }

    /** A return on a credit sale was settled against the debt (sales-service finishes the return on this). */
    public void returnCompleted(UUID saleId, UUID returnId, java.math.BigDecimal amount) {
        outbox.publish(EventTopics.PAYMENT, saleId.toString(), EventTypes.REFUND_COMPLETED,
                new RefundCompleted(saleId, returnId, amount));
        auditor.save(auditor.line("CREDIT", "RETURN_CREDITED").entity("RETURN", returnId, null)
                .correlation(saleId.toString())
                .summary("Return on a credit sale: " + amount + " taken off the customer's debt")
                .after(Auditor.map("amount", amount)));
    }

    public void returnFailed(UUID saleId, UUID returnId, String reason) {
        outbox.publish(EventTopics.PAYMENT, saleId.toString(), EventTypes.REFUND_FAILED,
                new RefundFailed(saleId, returnId, reason));
        auditor.save(auditor.line("CREDIT", "RETURN_REFUSED").entity("RETURN", returnId, null)
                .correlation(saleId.toString()).outcome(AuditEvent.FAILURE)
                .summary("Return on a credit sale could not be applied to the debt").reason(reason));
    }
}
