package com.isp.payment;

import com.isp.payment.gateway.StripeSignature;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class StripeSignatureTest {

    private static final String SECRET = "whsec_test_secret";
    private static final String BODY = "{\"type\":\"payment_intent.succeeded\"}";
    private static final Instant NOW = Instant.parse("2026-11-09T15:00:00Z");

    private String header(long timestamp, String body) {
        return "t=" + timestamp + ",v1=" + StripeSignature.hmac(SECRET, timestamp + "." + body);
    }

    @Test
    void acceptsAValidSignature() {
        assertThat(StripeSignature.verify(BODY, header(NOW.getEpochSecond(), BODY), SECRET, 300, NOW)).isTrue();
    }

    @Test
    void rejectsATamperedBody() {
        String h = header(NOW.getEpochSecond(), BODY);
        assertThat(StripeSignature.verify(BODY.replace("succeeded", "failed"), h, SECRET, 300, NOW)).isFalse();
    }

    @Test
    void rejectsTheWrongSecret() {
        assertThat(StripeSignature.verify(BODY, header(NOW.getEpochSecond(), BODY), "whsec_other", 300, NOW)).isFalse();
    }

    @Test
    void rejectsAReplayedOldRequest() {
        long old = NOW.getEpochSecond() - 3600;
        assertThat(StripeSignature.verify(BODY, header(old, BODY), SECRET, 300, NOW)).isFalse();
    }

    @Test
    void rejectsMissingOrMalformedHeaders() {
        assertThat(StripeSignature.verify(BODY, null, SECRET, 300, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, "garbage", SECRET, 300, NOW)).isFalse();
        assertThat(StripeSignature.verify(BODY, header(NOW.getEpochSecond(), BODY), "", 300, NOW)).isFalse();
    }
}
