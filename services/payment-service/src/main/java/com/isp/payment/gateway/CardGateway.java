package com.isp.payment.gateway;

import java.util.Map;
import java.util.UUID;

/**
 * Card processor port. Card numbers never reach our servers: the browser sends them straight to Stripe
 * (Stripe.js / Elements) and we only handle the PaymentIntent. Credit and debit cards use the same flow;
 * the processor tells us afterwards which kind it was (funding).
 */
public interface CardGateway {

    /** status: Stripe names (requires_payment_method, requires_action, processing, succeeded, canceled). */
    record Intent(String id, String clientSecret, String status, String funding, String lastError) { }

    Intent createIntent(UUID paymentId, long amountCents, String description, Map<String, String> metadata);

    Intent retrieve(String intentId);

    void cancel(String intentId);

    /** @return the processor's refund id. The idempotency key makes retries safe (no double refund). */
    String refund(String intentId, long amountCents, String idempotencyKey);
}
