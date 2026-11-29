package com.isp.credit.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.isp.common.web.BusinessException;
import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditMath;
import com.isp.credit.domain.CreditPurchase;
import com.isp.credit.domain.CreditSaleRef;
import com.isp.credit.domain.CreditStatus;
import com.isp.credit.domain.PurchaseStatus;
import com.isp.credit.domain.TransactionType;
import com.isp.credit.repo.CreditAccountRepository;
import com.isp.credit.repo.CreditPurchaseRepository;
import com.isp.credit.repo.CreditSaleRefRepository;
import com.isp.messaging.Events;
import com.isp.messaging.EventTypes;
import com.isp.messaging.events.Contracts.SaleCompletedLine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Charging a sale to a customer's credit. The account row is locked first, so two cashiers selling to the same
 * customer at the same moment are handled one after the other and the limit can never be exceeded.
 */
@Service
public class CreditPurchaseService {

    private static final Logger log = LoggerFactory.getLogger(CreditPurchaseService.class);

    /** Either approved (purchase + account) or rejected (message code + arguments). A rejection is a normal result. */
    public record Outcome(CreditPurchase purchase, CreditAccount account, String rejectCode, Object[] rejectArgs) {
        public boolean approved() {
            return purchase != null;
        }
    }

    private final CreditSaleRefRepository sales;
    private final CreditAccountRepository accounts;
    private final CreditPurchaseRepository purchases;
    private final CreditSettingsService settings;
    private final Ledger ledger;
    private final CreditEvents events;
    private final Clock clock;

    public CreditPurchaseService(CreditSaleRefRepository sales, CreditAccountRepository accounts,
                                 CreditPurchaseRepository purchases, CreditSettingsService settings, Ledger ledger,
                                 CreditEvents events, Clock clock) {
        this.sales = sales;
        this.accounts = accounts;
        this.purchases = purchases;
        this.settings = settings;
        this.ledger = ledger;
        this.events = events;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ sale lifecycle (from sales events)
    @Transactional
    public void openSale(UUID saleId, String saleNumber, UUID customerId, BigDecimal total, UUID branchId) {
        if (!sales.existsById(saleId)) {
            sales.save(new CreditSaleRef(saleId, saleNumber, customerId, total,
                    branchId != null ? branchId : UUID.fromString("00000000-0000-0000-0000-0000000000b1")));
        }
    }

    /**
     * Sale cancelled or expired. If it was already charged to credit and nothing has been paid on it yet,
     * the purchase is reversed and the credit is available again.
     */
    @Transactional
    public void saleCancelled(UUID saleId) {
        CreditSaleRef ref = sales.lockBySaleId(saleId).orElse(null);
        if (ref == null) {
            return;
        }
        if ("OPEN".equals(ref.getState())) {
            ref.setState("CLOSED");
            return;
        }
        if (!"CREDIT".equals(ref.getState())) {
            return;
        }
        CreditPurchase p = purchases.findBySaleId(saleId).orElse(null);
        if (p == null || p.getStatus() != PurchaseStatus.OPEN) {
            return;
        }
        CreditAccount a = accounts.lockById(p.getAccountId()).orElseThrow();
        if (p.getRemaining().compareTo(p.getAmount()) != 0) {
            log.error("Sale {} was cancelled after {} had been repaid: reverse the purchase by hand", p.getSaleNumber(),
                    p.getAmount().subtract(p.getRemaining()));
            return;
        }
        a.reversePurchase(p.getAmount());
        p.setRemaining(CreditMath.ZERO);
        p.setStatus(PurchaseStatus.REVERSED);
        ref.setState("CLOSED");
        events.refreshAlertLevel(a);
        accounts.saveAndFlush(a);
        ledger.record(a, TransactionType.REVERSAL, p.getAmount(), p.getId(), p.getSaleNumber(),
                "Sale " + p.getSaleNumber() + " cancelled: credit purchase reversed", Actor.SYSTEM, p.getBranchId());
        events.balanceUpdated(a);
    }

    /**
     * Goods from a credit sale came back: the debt of that purchase goes down by the value returned.
     * Only the part that is still unpaid can be settled this way; if the customer already repaid more than what is
     * left, the paid part must be refunded by hand and the return is reported as failed.
     */
    @Transactional
    public void returnForSale(UUID saleId, UUID returnId, BigDecimal amount) {
        CreditPurchase p = purchases.findBySaleId(saleId).orElse(null);
        if (p == null) {
            events.returnFailed(saleId, returnId, "This sale was not paid on credit");
            return;
        }
        CreditAccount a = accounts.lockById(p.getAccountId()).orElseThrow();
        BigDecimal value = CreditMath.money(amount);
        if (p.getStatus() != PurchaseStatus.OPEN || value.compareTo(p.getRemaining()) > 0) {
            events.returnFailed(saleId, returnId, "Only " + p.getRemaining().toPlainString()
                    + " of this credit purchase is still unpaid; refund the rest of the return by hand");
            return;
        }
        a.reversePurchase(value);
        p.setRemaining(CreditMath.money(p.getRemaining().subtract(value)));
        if (p.getRemaining().signum() == 0) {
            p.setStatus(PurchaseStatus.PAID);
        }
        events.refreshAlertLevel(a);
        accounts.saveAndFlush(a);
        ledger.record(a, TransactionType.REVERSAL, value, p.getId(), p.getSaleNumber(),
                "Goods returned from sale " + p.getSaleNumber() + ": debt reduced by " + value, Actor.SYSTEM,
                p.getBranchId());
        events.balanceUpdated(a);
        events.returnCompleted(saleId, returnId, value);
    }

    /** SaleCompleted arrives after the purchase: remember which products were bought. */
    @Transactional
    public void saleCompleted(UUID saleId, List<SaleCompletedLine> lines) {
        purchases.findBySaleId(saleId).ifPresent(p -> {
            if (p.getLinesJson() == null && lines != null) {
                List<StoredLine> stored = lines.stream()
                        .map(l -> new StoredLine(l.sku(), l.name(), l.quantity(), l.unitPrice())).toList();
                p.setLinesJson(Events.toJson(stored));
            }
        });
    }

    public record StoredLine(String sku, String name, int quantity, BigDecimal unitPrice) { }

    public static final TypeReference<List<StoredLine>> LINES = new TypeReference<>() { };

    // ------------------------------------------------------------------ the purchase
    @Transactional
    public Outcome authorize(UUID saleId, Actor actor, UUID branchId) {
        CreditSaleRef sale = sales.lockBySaleId(saleId)
                .filter(s -> branchId == null || branchId.equals(s.getBranchId()))   // only from the sale's own branch
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.credit_sale_not_ready"));

        var existing = purchases.findBySaleId(saleId);
        if (existing.isPresent()) {                                      // the cashier clicked twice: same answer
            CreditPurchase p = existing.get();
            return new Outcome(p, accounts.findById(p.getAccountId()).orElseThrow(), null, null);
        }
        if (!"OPEN".equals(sale.getState())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.credit_sale_closed");
        }
        if (sale.getCustomerId() == null) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "error.sale_without_customer");
        }

        CreditAccount a = accounts.lockByCustomerId(sale.getCustomerId()).orElse(null);
        if (a == null) {
            return reject(sale, null, "error.no_credit_account");
        }
        if (a.getStatus() != CreditStatus.ACTIVE) {
            return reject(sale, a, "error.credit_account_not_active", a.getStatus().name());
        }
        LocalDate today = LocalDate.now(clock);
        if (a.expired(today)) {
            return reject(sale, a, "error.credit_account_expired", a.getExpiresOn().toString());
        }
        if (!CreditMath.canPurchase(a.getCreditLimit(), a.getOutstanding(), sale.getTotal())) {
            return reject(sale, a, "error.insufficient_credit", a.available().toPlainString(),
                    sale.getTotal().toPlainString());
        }

        a.addPurchase(sale.getTotal());
        CreditPurchase p = new CreditPurchase();
        p.setAccountId(a.getId());
        p.setSaleId(saleId);
        p.setBranchId(sale.getBranchId());
        p.setSaleNumber(sale.getSaleNumber());
        p.setAmount(sale.getTotal());
        p.setRemaining(sale.getTotal());
        p.setDueDate(today.plusDays(settings.get().getPaymentTermDays()));
        p.setCreatedBy(actor.id());
        p.setCreatedByName(actor.name());
        p = purchases.save(p);
        sale.setState("CREDIT");
        events.refreshAlertLevel(a);
        accounts.saveAndFlush(a);
        ledger.record(a, TransactionType.PURCHASE, p.getAmount(), p.getId(), p.getSaleNumber(),
                "Credit purchase, sale " + p.getSaleNumber() + ", due " + p.getDueDate(), actor, p.getBranchId());
        events.purchaseApproved(p, a);
        events.balanceUpdated(a);
        return new Outcome(p, a, null, null);
    }

    private Outcome reject(CreditSaleRef sale, CreditAccount a, String code, Object... args) {
        events.purchaseRejected(sale, a, code);
        return new Outcome(null, a, code, args);
    }
}
