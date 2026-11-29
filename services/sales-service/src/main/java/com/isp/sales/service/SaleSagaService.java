package com.isp.sales.service;

import com.isp.sales.audit.Auditor;
import com.isp.sales.domain.Sale;
import com.isp.sales.domain.SaleLine;
import com.isp.sales.domain.SaleStatus;
import com.isp.sales.repo.SaleRepository;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.CostedLine;
import com.isp.messaging.events.Contracts.SaleAwaitingPayment;
import com.isp.messaging.events.Contracts.SaleCancelled;
import com.isp.messaging.events.Contracts.SaleCompleted;
import com.isp.messaging.events.Contracts.SaleCompletedLine;
import com.isp.messaging.events.Contracts.Shortage;
import com.isp.messaging.events.Contracts.StockCommitRequested;
import com.isp.messaging.audit.AuditEvent;
import com.isp.messaging.events.Contracts.StockReleaseRequested;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * State machine of a sale. Every handler locks the sale row, ignores events that do not fit the current state
 * (duplicates, late or out-of-order messages) and publishes what happens next through the outbox.
 */
@Service
public class SaleSagaService {

    private static final Logger log = LoggerFactory.getLogger(SaleSagaService.class);

    private final SaleRepository sales;
    private final OutboxService outbox;
    private final Auditor auditor;

    public SaleSagaService(SaleRepository sales, OutboxService outbox, Auditor auditor) {
        this.sales = sales;
        this.outbox = outbox;
        this.auditor = auditor;
    }

    /** One audit line about a sale; the sale id is the correlation id shared with the other services. */
    private void audit(Sale s, String action, String outcome, String summary, String reason,
                       java.util.Map<String, Object> before, java.util.Map<String, Object> after) {
        auditor.save(auditor.line("SALES", action).entity("SALE", s.getId(), s.getSaleNumber())
                .branch(s.getBranchId()).correlation(s.getId().toString()).outcome(outcome)
                .summary(summary).reason(reason).before(before).after(after));
    }

    // ---------------------------------------------------------------- inventory replies
    @Transactional
    public void onStockReserved(UUID saleId) {
        sales.lockById(saleId).ifPresent(s -> {
            if (s.getStatus() == SaleStatus.PENDING_STOCK) {
                s.setStatus(SaleStatus.AWAITING_PAYMENT);
                outbox.publish(EventTopics.SALES, saleId.toString(), EventTypes.SALE_AWAITING_PAYMENT,
                        new SaleAwaitingPayment(saleId, s.getSaleNumber(), s.getCustomerId(), s.getTotal(),
                                s.getBranchId()));
            } else if (s.getStatus() == SaleStatus.CANCELLED) {
                // cancelled while the reservation was in flight: give the stock back
                outbox.publish(EventTopics.SALES, saleId.toString(), EventTypes.STOCK_RELEASE_REQUESTED,
                        new StockReleaseRequested(saleId));
            }
        });
    }

    @Transactional
    public void onStockReservationFailed(UUID saleId, List<Shortage> shortages) {
        sales.lockById(saleId).ifPresent(s -> {
            if (s.getStatus() == SaleStatus.PENDING_STOCK) {
                s.setStatus(SaleStatus.STOCK_FAILED);
                s.setFailureReason(shortages.stream()
                        .map(x -> x.productId() + ": requested " + x.requested() + ", available " + x.available())
                        .collect(Collectors.joining("; ")));
                audit(s, "STOCK_FAILED", AuditEvent.FAILURE, "Sale " + s.getSaleNumber() + " could not reserve stock",
                        s.getFailureReason(), null, Auditor.map("status", s.getStatus().name()));
            }
        });
    }

    @Transactional
    public void onReservationExpired(UUID saleId) {
        sales.lockById(saleId).ifPresent(s -> {
            if (s.getStatus() == SaleStatus.PENDING_STOCK || s.getStatus() == SaleStatus.AWAITING_PAYMENT) {
                s.setStatus(SaleStatus.EXPIRED);
                s.setFailureReason("Stock reservation expired before payment");
                publishCancelled(s, "EXPIRED");
                audit(s, "EXPIRED", AuditEvent.FAILURE, "Sale " + s.getSaleNumber() + " expired before payment",
                        s.getFailureReason(), null, Auditor.map("status", s.getStatus().name()));
            }
        });
    }

    @Transactional
    public void onStockCommitted(UUID saleId, List<CostedLine> costs) {
        sales.lockById(saleId).ifPresent(s -> {
            if (s.isStockCommitted()) {
                return;
            }
            Map<String, CostedLine> byProduct = costs.stream()
                    .collect(Collectors.toMap(c -> c.productId() + ":" + c.unit(), Function.identity(), (a, b) -> a));
            for (SaleLine line : s.getLines()) {
                CostedLine c = byProduct.get(line.getProductId() + ":" + line.getUnit());
                if (c != null) {
                    line.setUnitCost(c.unitCost());
                }
            }
            s.setStockCommitted(true);
            if (s.isPaid()) {
                complete(s);
            }
        });
    }

    @Transactional
    public void onStockCommitFailed(UUID saleId, String reason) {
        sales.lockById(saleId).ifPresent(s -> {
            if (!s.isStockCommitted() && s.getStatus() != SaleStatus.COMPLETED) {
                s.setStatus(SaleStatus.COMMIT_FAILED);
                s.setFailureReason("Stock commit failed: " + reason);
                log.error("Sale {} could not commit stock ({}): payment must be refunded", s.getSaleNumber(), reason);
                audit(s, "COMMIT_FAILED", AuditEvent.FAILURE, "Sale " + s.getSaleNumber()
                        + " was paid but stock could not be committed: refund needed", reason, null,
                        Auditor.map("status", s.getStatus().name()));
            }
        });
    }

    // ---------------------------------------------------------------- payment events (payment-service, Phase 5)
    @Transactional
    public void onPaymentCompleted(UUID saleId) {
        onPaymentCompleted(saleId, null);
    }

    /** method is "CREDIT" when the sale was charged to the customer's credit line (receipt says so). */
    @Transactional
    public void onPaymentCompleted(UUID saleId, String method) {
        sales.lockById(saleId).ifPresent(s -> {
            SaleStatus st = s.getStatus();
            if (s.isPaid() || st == SaleStatus.COMPLETED) {
                return;
            }
            if (st != SaleStatus.AWAITING_PAYMENT && st != SaleStatus.AWAITING_CLEARANCE) {
                log.error("Payment received for sale {} in status {}: manual review / refund needed",
                        s.getSaleNumber(), st);
                return;
            }
            s.setPaid(true);
            if ("CREDIT".equalsIgnoreCase(method)) {
                s.setOnCredit(true);
            }
            requestCommit(s);
            if (s.isStockCommitted()) {
                complete(s);
            } else {
                s.setStatus(SaleStatus.PAID);
            }
        });
    }

    /** credit-service tells when the credit purchase is due (printed on the receipt). */
    @Transactional
    public void onCreditApproved(UUID saleId, java.time.LocalDate dueDate) {
        sales.lockById(saleId).ifPresent(s -> {
            s.setOnCredit(true);
            s.setCreditDueDate(dueDate);
        });
    }

    /** A check was accepted: goods are released to the customer now, the sale completes when the check clears. */
    @Transactional
    public void onPaymentAwaitingClearance(UUID saleId) {
        sales.lockById(saleId).ifPresent(s -> {
            if (s.getStatus() == SaleStatus.AWAITING_PAYMENT) {
                s.setStatus(SaleStatus.AWAITING_CLEARANCE);
                requestCommit(s);
            }
        });
    }

    // ---------------------------------------------------------------- cashier action
    /** Cashier cancellation of an unpaid sale; the caller has already checked cancellable(). */
    @Transactional
    public void cancel(Sale s, String reason) {
        String was = s.getStatus().name();
        s.setStatus(SaleStatus.CANCELLED);
        s.setCancelReason(reason);
        s.setCancelledAt(Instant.now());
        outbox.publish(EventTopics.SALES, s.getId().toString(), EventTypes.STOCK_RELEASE_REQUESTED,
                new StockReleaseRequested(s.getId()));
        publishCancelled(s, reason);
        audit(s, "CANCEL", AuditEvent.SUCCESS, "Sale " + s.getSaleNumber() + " cancelled", reason,
                Auditor.map("status", was), Auditor.map("status", "CANCELLED"));
    }

    // ---------------------------------------------------------------- helpers
    private void requestCommit(Sale s) {
        if (!s.isCommitRequested()) {
            s.setCommitRequested(true);
            outbox.publish(EventTopics.SALES, s.getId().toString(), EventTypes.STOCK_COMMIT_REQUESTED,
                    new StockCommitRequested(s.getId()));
        }
    }

    private void complete(Sale s) {
        s.setStatus(SaleStatus.COMPLETED);
        s.setCompletedAt(Instant.now());
        List<SaleCompletedLine> lines = s.getLines().stream()
                .map(l -> new SaleCompletedLine(l.getProductId(), l.getSku(), l.getProductName(), l.getQuantity(),
                        l.getUnitPrice(), l.getUnitCost(), l.getUnit()))
                .toList();
        outbox.publish(EventTopics.SALES, s.getId().toString(), EventTypes.SALE_COMPLETED,
                new SaleCompleted(s.getId(), s.getSaleNumber(), s.getCustomerId(), s.getSubtotal(),
                        s.getDiscountAmount(), s.getTaxAmount(), s.getTotal(), s.getCashierId(), s.getCompletedAt(),
                        lines, s.getBranchId()));
        audit(s, "COMPLETE", AuditEvent.SUCCESS, "Sale " + s.getSaleNumber() + " completed, total " + s.getTotal(),
                null, null, Auditor.map("status", "COMPLETED", "total", s.getTotal(), "onCredit", s.isOnCredit()));
    }

    private void publishCancelled(Sale s, String reason) {
        outbox.publish(EventTopics.SALES, s.getId().toString(), EventTypes.SALE_CANCELLED,
                new SaleCancelled(s.getId(), s.getSaleNumber(), reason, Instant.now(), s.getBranchId()));
    }
}
