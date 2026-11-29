package com.isp.credit.gateway;

import java.util.UUID;

/**
 * Card processor port for repayments. Only the development gateway exists in this phase: the repayment waits as
 * PENDING until someone confirms or declines it (Approve / Decline buttons). A Stripe implementation can be added
 * behind this interface without touching the credit rules.
 */
public interface CardGateway {

    /** @return the processor's reference for the new card payment. */
    String createIntent(UUID paymentId, long amountCents, String description);
}
