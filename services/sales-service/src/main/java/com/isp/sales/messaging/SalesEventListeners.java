package com.isp.sales.messaging;

import com.isp.sales.domain.CustomerInfo;
import com.isp.sales.domain.ProductBranchInfo;
import com.isp.sales.domain.ProductInfo;
import com.isp.sales.repo.CustomerInfoRepository;
import com.isp.sales.repo.ProductBranchInfoRepository;
import com.isp.sales.repo.ProductInfoRepository;
import com.isp.sales.service.SaleReturnService;
import com.isp.sales.service.SaleSagaService;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.CustomerSnapshot;
import com.isp.messaging.events.Contracts.PaymentAwaitingClearance;
import com.isp.messaging.events.Contracts.PaymentCompleted;
import com.isp.messaging.events.Contracts.ProductBranchAssigned;
import com.isp.messaging.events.Contracts.ProductBranchUnassigned;
import com.isp.messaging.events.Contracts.ProductSnapshot;
import com.isp.messaging.events.Contracts.RefundCompleted;
import com.isp.messaging.events.Contracts.RefundFailed;
import com.isp.messaging.events.Contracts.StockCommitFailed;
import com.isp.messaging.events.Contracts.StockCommitted;
import com.isp.messaging.events.Contracts.StockReservationExpired;
import com.isp.messaging.events.Contracts.StockReservationFailed;
import com.isp.messaging.events.Contracts.StockReserved;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** Inbound events: inventory replies and payment results (saga), plus product/customer copies. All idempotent. */
@Component
public class SalesEventListeners {

    private final SaleSagaService saga;
    private final SaleReturnService returns;
    private final ProductInfoRepository products;
    private final ProductBranchInfoRepository productBranches;
    private final CustomerInfoRepository customers;
    private final InboxService inbox;

    public SalesEventListeners(SaleSagaService saga, SaleReturnService returns, ProductInfoRepository products,
                               ProductBranchInfoRepository productBranches, CustomerInfoRepository customers, InboxService inbox) {
        this.saga = saga;
        this.returns = returns;
        this.products = products;
        this.productBranches = productBranches;
        this.customers = customers;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.INVENTORY, groupId = "sales-inventory-events")
    @Transactional
    public void onInventory(String message) {
        EventEnvelope e = Events.parse(message);
        if (!relevant(e.type(), EventTypes.STOCK_RESERVED, EventTypes.STOCK_RESERVATION_FAILED,
                EventTypes.STOCK_RESERVATION_EXPIRED, EventTypes.STOCK_COMMITTED, EventTypes.STOCK_COMMIT_FAILED)
                || !inbox.markProcessed(e.eventId(), "sales-inventory-events")) {
            return;
        }
        switch (e.type()) {
            case EventTypes.STOCK_RESERVED -> saga.onStockReserved(e.payloadAs(StockReserved.class).saleId());
            case EventTypes.STOCK_RESERVATION_FAILED -> {
                var p = e.payloadAs(StockReservationFailed.class);
                saga.onStockReservationFailed(p.saleId(), p.shortages());
            }
            case EventTypes.STOCK_RESERVATION_EXPIRED ->
                    saga.onReservationExpired(e.payloadAs(StockReservationExpired.class).saleId());
            case EventTypes.STOCK_COMMITTED -> {
                var p = e.payloadAs(StockCommitted.class);
                saga.onStockCommitted(p.saleId(), p.lines());
            }
            case EventTypes.STOCK_COMMIT_FAILED -> {
                var p = e.payloadAs(StockCommitFailed.class);
                saga.onStockCommitFailed(p.saleId(), p.reason());
            }
            default -> { }
        }
    }

    @KafkaListener(topics = EventTopics.PAYMENT, groupId = "sales-payment-events")
    @Transactional
    public void onPayment(String message) {
        EventEnvelope e = Events.parse(message);
        if (!relevant(e.type(), EventTypes.PAYMENT_COMPLETED, EventTypes.PAYMENT_AWAITING_CLEARANCE,
                EventTypes.REFUND_COMPLETED, EventTypes.REFUND_FAILED)
                || !inbox.markProcessed(e.eventId(), "sales-payment-events")) {
            return;
        }
        switch (e.type()) {
            case EventTypes.PAYMENT_COMPLETED -> {
                var p = e.payloadAs(PaymentCompleted.class);
                saga.onPaymentCompleted(p.saleId(), p.method());
            }
            case EventTypes.PAYMENT_AWAITING_CLEARANCE ->
                    saga.onPaymentAwaitingClearance(e.payloadAs(PaymentAwaitingClearance.class).saleId());
            case EventTypes.REFUND_COMPLETED -> returns.onRefundCompleted(e.payloadAs(RefundCompleted.class).returnId());
            case EventTypes.REFUND_FAILED -> {
                var p = e.payloadAs(RefundFailed.class);
                returns.onRefundFailed(p.returnId(), p.reason());
            }
            default -> { }
        }
    }

    @KafkaListener(topics = EventTopics.CREDIT, groupId = "sales-credit-events")
    @Transactional
    public void onCredit(String message) {
        EventEnvelope e = Events.parse(message);
        if (EventTypes.CREDIT_PURCHASE_APPROVED.equals(e.type())
                && inbox.markProcessed(e.eventId(), "sales-credit-events")) {
            var p = e.payloadAs(com.isp.messaging.events.Contracts.CreditPurchaseEvent.class);
            saga.onCreditApproved(p.saleId(), p.dueDate());
        }
    }

    @KafkaListener(topics = EventTopics.PRODUCT, groupId = "sales-product-events")
    @Transactional
    public void onProduct(String message) {
        EventEnvelope e = Events.parse(message);
        if (!relevant(e.type(), EventTypes.PRODUCT_CREATED, EventTypes.PRODUCT_UPDATED, EventTypes.PRODUCT_DELETED,
                EventTypes.PRODUCT_BRANCH_ASSIGNED, EventTypes.PRODUCT_BRANCH_UNASSIGNED)
                || !inbox.markProcessed(e.eventId(), "sales-product-events")) {
            return;
        }
        switch (e.type()) {
            case EventTypes.PRODUCT_BRANCH_ASSIGNED -> {
                ProductBranchAssigned a = e.payloadAs(ProductBranchAssigned.class);
                copyProduct(a.product(), false);
                ProductBranchInfo here = productBranches
                        .findById(new com.isp.sales.domain.ProductBranchInfoId(a.productId(), a.branchId()))
                        .orElseGet(() -> new ProductBranchInfo(a.productId(), a.branchId()));
                here.setActive(true);
                here.setPriceOverride(a.priceOverride());
                here.setUpdatedAt(Instant.now());
                productBranches.save(here);
            }
            case EventTypes.PRODUCT_BRANCH_UNASSIGNED -> {
                ProductBranchUnassigned u = e.payloadAs(ProductBranchUnassigned.class);
                productBranches.findById(new com.isp.sales.domain.ProductBranchInfoId(u.productId(), u.branchId()))
                        .ifPresent(b -> {
                            b.setActive(false);
                            b.setUpdatedAt(Instant.now());
                        });
            }
            default -> copyProduct(e.payloadAs(ProductSnapshot.class), EventTypes.PRODUCT_DELETED.equals(e.type()));
        }
    }

    private void copyProduct(ProductSnapshot p, boolean deleted) {
        ProductInfo info = products.findById(p.productId()).orElseGet(() -> new ProductInfo(p.productId()));
        info.setSku(p.sku());
        info.setBarcode(p.barcode());
        info.setName(p.name());
        info.setSellingPrice(p.sellingPrice());
        info.setWholesalePrice(p.wholesalePrice());
        info.setProductType(p.productType() == null ? "RETAIL" : p.productType());
        info.setUnitsPerCase(p.unitsPerCase());
        info.setCasePrice(p.casePrice());
        info.setImageUrl(p.imageUrl());
        info.getPriceTiers().clear();
        if (p.priceTiers() != null) {
            p.priceTiers().forEach(t -> info.getPriceTiers()
                    .add(new com.isp.sales.domain.PriceTierInfo(t.minQuantity(), t.unitPrice())));
        }
        info.setActive(p.active() && !deleted);
        info.setUpdatedAt(Instant.now());
        products.save(info);
    }

    @KafkaListener(topics = EventTopics.CUSTOMER, groupId = "sales-customer-events")
    @Transactional
    public void onCustomer(String message) {
        EventEnvelope e = Events.parse(message);
        if (!relevant(e.type(), EventTypes.CUSTOMER_CREATED, EventTypes.CUSTOMER_UPDATED)
                || !inbox.markProcessed(e.eventId(), "sales-customer-events")) {
            return;
        }
        CustomerSnapshot c = e.payloadAs(CustomerSnapshot.class);
        CustomerInfo info = customers.findById(c.customerId()).orElseGet(() -> new CustomerInfo(c.customerId()));
        info.setCustomerNumber(c.customerNumber());
        info.setDisplayName(c.displayName());
        info.setPriceLevel(c.priceLevel() == null ? "RETAIL" : c.priceLevel());
        info.setActive(c.active());
        info.setUpdatedAt(Instant.now());
        customers.save(info);
    }

    private static boolean relevant(String type, String... accepted) {
        for (String a : accepted) {
            if (a.equals(type)) {
                return true;
            }
        }
        return false;
    }
}
