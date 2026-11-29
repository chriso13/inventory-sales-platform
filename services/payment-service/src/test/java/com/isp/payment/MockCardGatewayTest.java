package com.isp.payment;

import com.isp.payment.gateway.CardGateway.Intent;
import com.isp.payment.gateway.MockCardGateway;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MockCardGatewayTest {

    private final MockCardGateway gateway = new MockCardGateway();

    @Test
    void newIntentWaitsForTheCustomer() {
        Intent i = gateway.createIntent(UUID.randomUUID(), 1999, "Sale S-1", Map.of());
        assertThat(i.id()).startsWith("pi_mock_");
        assertThat(i.clientSecret()).isNotBlank();
        assertThat(i.status()).isEqualTo("requires_payment_method");
    }

    @Test
    void theResultCanBeSetToSuccessWithTheCardType() {
        Intent i = gateway.createIntent(UUID.randomUUID(), 500, "x", Map.of());
        gateway.setResult(i.id(), true, "debit");
        Intent done = gateway.retrieve(i.id());
        assertThat(done.status()).isEqualTo("succeeded");
        assertThat(done.funding()).isEqualTo("debit");
        assertThat(done.lastError()).isNull();
    }

    @Test
    void aDeclinedCardKeepsTheIntentOpenWithAnError() {
        Intent i = gateway.createIntent(UUID.randomUUID(), 500, "x", Map.of());
        gateway.setResult(i.id(), false, "credit");
        Intent failed = gateway.retrieve(i.id());
        assertThat(failed.status()).isEqualTo("requires_payment_method");
        assertThat(failed.lastError()).isNotBlank();
    }

    @Test
    void cancelMarksTheIntentCanceled() {
        Intent i = gateway.createIntent(UUID.randomUUID(), 500, "x", Map.of());
        gateway.cancel(i.id());
        assertThat(gateway.retrieve(i.id()).status()).isEqualTo("canceled");
    }

    @Test
    void refundIdsAreStableForTheSameKey() {
        String a = gateway.refund("pi_1", 100, "key-1234-abcd-5678-efgh");
        String b = gateway.refund("pi_1", 100, "key-1234-abcd-5678-efgh");
        String c = gateway.refund("pi_1", 100, "other-key-0000-1111");
        assertThat(a).startsWith("re_mock_").isEqualTo(b).isNotEqualTo(c);
    }

    @Test
    void unknownIntentsAreReportedAsNotPaid() {
        assertThat(gateway.retrieve("pi_unknown").status()).isEqualTo("requires_payment_method");
    }
}
