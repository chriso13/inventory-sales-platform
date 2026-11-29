package com.isp.payment.domain;

import java.util.EnumSet;
import java.util.Set;

public enum PaymentStatus {
    PENDING,              // card: waiting for the customer to confirm the payment
    AWAITING_CLEARANCE,   // check accepted, not cleared yet
    SUCCEEDED,
    FAILED,
    CANCELLED,
    BOUNCED,              // check returned unpaid
    PARTIALLY_REFUNDED,
    REFUNDED;

    /** Statuses whose money was actually received (counts as paid; may later be refunded). */
    public static final Set<PaymentStatus> RECEIVED = EnumSet.of(SUCCEEDED, PARTIALLY_REFUNDED, REFUNDED);
    /** Statuses that use up part of the balance due. */
    public static final Set<PaymentStatus> COUNTED = EnumSet.of(PENDING, AWAITING_CLEARANCE, SUCCEEDED,
            PARTIALLY_REFUNDED, REFUNDED);
    public static final Set<PaymentStatus> REFUNDABLE = EnumSet.of(SUCCEEDED, PARTIALLY_REFUNDED);
}
