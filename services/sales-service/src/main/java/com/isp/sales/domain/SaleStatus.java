package com.isp.sales.domain;

/**
 * PENDING_STOCK -> AWAITING_PAYMENT -> (AWAITING_CLEARANCE) -> PAID -> COMPLETED.
 * Terminal failures: CANCELLED, STOCK_FAILED, EXPIRED, COMMIT_FAILED (paid but stock could not be committed).
 */
public enum SaleStatus {
    PENDING_STOCK, AWAITING_PAYMENT, AWAITING_CLEARANCE, PAID, COMPLETED, CANCELLED, STOCK_FAILED, EXPIRED,
    COMMIT_FAILED;

    public boolean cancellable() {
        return this == PENDING_STOCK || this == AWAITING_PAYMENT;
    }
}
