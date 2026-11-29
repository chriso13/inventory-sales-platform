package com.isp.payment.gateway;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Development gateway (default): behaves like a processor but lets you decide the result with the dev endpoint
 * POST /api/v1/payments/{id}/dev/card-result. State is in memory only. Never use in production.
 */
@Component
@ConditionalOnProperty(name = "payments.card-gateway", havingValue = "mock", matchIfMissing = true)
public class MockCardGateway implements CardGateway {

    private final Map<String, Intent> intents = new ConcurrentHashMap<>();

    @Override
    public Intent createIntent(UUID paymentId, long amountCents, String description, Map<String, String> metadata) {
        String id = "pi_mock_" + paymentId.toString().replace("-", "");
        Intent intent = new Intent(id, id + "_secret_mock", "requires_payment_method", null, null);
        intents.put(id, intent);
        return intent;
    }

    @Override
    public Intent retrieve(String intentId) {
        return intents.getOrDefault(intentId, new Intent(intentId, null, "requires_payment_method", null, null));
    }

    @Override
    public void cancel(String intentId) {
        Intent i = retrieve(intentId);
        intents.put(intentId, new Intent(i.id(), i.clientSecret(), "canceled", i.funding(), i.lastError()));
    }

    @Override
    public String refund(String intentId, long amountCents, String idempotencyKey) {
        return "re_mock_" + idempotencyKey.replace("-", "").substring(0, Math.min(16, idempotencyKey.length()));
    }

    /** Test helper used by the dev endpoint and the integration tests. */
    public void setResult(String intentId, boolean success, String funding) {
        Intent i = retrieve(intentId);
        intents.put(intentId, success
                ? new Intent(i.id(), i.clientSecret(), "succeeded", funding, null)
                : new Intent(i.id(), i.clientSecret(), "requires_payment_method", null, "Your card was declined."));
    }
}
