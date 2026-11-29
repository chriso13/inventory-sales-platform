package com.isp.messaging;

public final class EventTypes {
    private EventTypes() { }
    // product.events
    public static final String PRODUCT_CREATED = "ProductCreated";
    public static final String PRODUCT_UPDATED = "ProductUpdated";
    public static final String PRODUCT_DELETED = "ProductDeleted";
    public static final String PRODUCT_BRANCH_ASSIGNED = "ProductBranchAssigned";
    public static final String PRODUCT_BRANCH_UNASSIGNED = "ProductBranchUnassigned";
    // inventory.events (stock transfers between branches)
    public static final String STOCK_TRANSFER_STATUS_CHANGED = "StockTransferStatusChanged";
    // sales.events -> inventory (saga commands)
    public static final String STOCK_RESERVATION_REQUESTED = "StockReservationRequested";
    public static final String STOCK_COMMIT_REQUESTED = "StockCommitRequested";
    public static final String STOCK_RELEASE_REQUESTED = "StockReleaseRequested";
    public static final String STOCK_RETURN_REQUESTED = "StockReturnRequested";
    // inventory.events (saga replies + business events)
    public static final String STOCK_RESERVED = "StockReserved";
    public static final String STOCK_RESERVATION_FAILED = "StockReservationFailed";
    public static final String STOCK_COMMITTED = "StockCommitted";
    public static final String STOCK_COMMIT_FAILED = "StockCommitFailed";
    public static final String STOCK_RELEASED = "StockReleased";
    public static final String STOCK_RESERVATION_EXPIRED = "StockReservationExpired";
    public static final String STOCK_RETURNED = "StockReturned";
    public static final String LOW_STOCK_DETECTED = "LowStockDetected";
    public static final String STOCK_MOVEMENT_RECORDED = "StockMovementRecorded";
    /** Wholesale cases were converted into retail units (an internal transfer, not a sale or a purchase). */
    public static final String STOCK_CONVERTED = "inventory.stock.converted";
    /** Who did what (audit.events). */
    public static final String AUDIT_RECORDED = "audit.recorded";
    /** The full audit line (see AuditEvent); consumed only by audit-service. */
    public static final String AUDIT_EVENT = "audit.event";
    // customer.events
    public static final String CUSTOMER_CREATED = "CustomerCreated";
    public static final String CUSTOMER_UPDATED = "CustomerUpdated";
    // sales.events (business events)
    public static final String SALE_AWAITING_PAYMENT = "SaleAwaitingPayment";
    public static final String SALE_COMPLETED = "SaleCompleted";
    public static final String SALE_CANCELLED = "SaleCancelled";
    // payment.events -> sales (published by payment-service in Phase 5)
    public static final String PAYMENT_COMPLETED = "PaymentCompleted";
    public static final String PAYMENT_AWAITING_CLEARANCE = "PaymentAwaitingClearance";
    // payment.events (published by payment-service)
    public static final String PAYMENT_STATUS_CHANGED = "PaymentStatusChanged";
    public static final String REFUND_COMPLETED = "RefundCompleted";
    public static final String REFUND_FAILED = "RefundFailed";
    // sales.events -> payment-service
    public static final String REFUND_REQUESTED = "RefundRequested";
    // sales.events (returns, for reporting)
    public static final String SALE_RETURNED = "SaleReturned";
    // report.events (consumed by notification-service in Phase 7)
    public static final String REPORT_READY = "ReportReady";
    // credit.events (published by credit-service; names follow the requirements document)
    public static final String CREDIT_ACCOUNT_CREATED = "credit.account.created";
    public static final String CREDIT_LIMIT_UPDATED = "credit.limit.updated";
    public static final String CREDIT_PURCHASE_APPROVED = "credit.purchase.approved";
    public static final String CREDIT_PURCHASE_REJECTED = "credit.purchase.rejected";
    public static final String CREDIT_PAYMENT_RECEIVED = "credit.payment.received";
    public static final String CREDIT_PAYMENT_FAILED = "credit.payment.failed";
    public static final String CREDIT_BALANCE_UPDATED = "credit.balance.updated";
    public static final String CREDIT_ACCOUNT_SUSPENDED = "credit.account.suspended";
    public static final String CREDIT_ACCOUNT_REACTIVATED = "credit.account.reactivated";
    public static final String CREDIT_ACCOUNT_CLOSED = "credit.account.closed";
    public static final String CREDIT_LIMIT_ALERT = "credit.limit.alert";
    public static final String CREDIT_PAYMENT_REMINDER = "credit.payment.reminder";
    public static final String CREDIT_PURCHASE_WRITTEN_OFF = "credit.purchase.written_off";
    // branch.events (published by branch-service)
    public static final String BRANCH_CREATED = "branch.created";
    public static final String BRANCH_UPDATED = "branch.updated";
    public static final String BUSINESS_SETTINGS_UPDATED = "business.settings.updated";
    public static final String SUPPLIER_UPSERTED = "supplier.upserted";
    public static final String SUPPLIER_DELETED = "supplier.deleted";
    public static final String GOODS_RECEIVED = "goods.received";
    public static final String PURCHASE_ORDER_STATUS_CHANGED = "purchase_order.status_changed";
    public static final String REGISTER_SHIFT_OPENED = "register.shift_opened";
    public static final String REGISTER_SHIFT_CLOSED = "register.shift_closed";
    public static final String SUPPLIER_BILL_STATUS_CHANGED = "supplier_bill.status_changed";
    public static final String SUPPLIER_PAYMENT_RECORDED = "supplier_payment.recorded";
    public static final String SUPPLIER_PAYMENT_VOIDED = "supplier_payment.voided";
}
