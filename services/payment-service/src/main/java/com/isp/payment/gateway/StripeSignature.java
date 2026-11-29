package com.isp.payment.gateway;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

/** Verifies the Stripe-Signature header ("t=timestamp,v1=hmac") of a webhook against the raw request body. */
public final class StripeSignature {
    private StripeSignature() { }

    public static boolean verify(String payload, String header, String secret, long toleranceSeconds, Instant now) {
        if (payload == null || header == null || secret == null || secret.isBlank()) {
            return false;
        }
        String timestamp = null;
        java.util.List<String> signatures = new java.util.ArrayList<>();
        for (String part : header.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length == 2) {
                if (kv[0].equals("t")) {
                    timestamp = kv[1];
                } else if (kv[0].equals("v1")) {
                    signatures.add(kv[1]);
                }
            }
        }
        if (timestamp == null || signatures.isEmpty()) {
            return false;
        }
        long t;
        try {
            t = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return false;
        }
        if (Math.abs(now.getEpochSecond() - t) > toleranceSeconds) {
            return false;                                       // replayed or very old request
        }
        byte[] expected = hmac(secret, timestamp + "." + payload).getBytes(StandardCharsets.UTF_8);
        for (String s : signatures) {
            if (MessageDigest.isEqual(expected, s.getBytes(StandardCharsets.UTF_8))) {   // constant time
                return true;
            }
        }
        return false;
    }

    public static String hmac(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            StringBuilder sb = new StringBuilder();
            for (byte b : mac.doFinal(data.getBytes(StandardCharsets.UTF_8))) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
