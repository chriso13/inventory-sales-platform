package com.isp.audit.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** SHA-256 chain and HMAC seals. The same code writes and verifies, so the two can never disagree. */
public final class AuditHasher {
    private AuditHasher() { }

    /** Hash of the "row before the first one". */
    public static final String GENESIS = "0".repeat(64);
    private static final char FIELD = '\u001f';
    private static final char ROW = '\u001e';

    public static String hash(String prevHash, AuditFields f) {
        StringBuilder sb = new StringBuilder(512).append(prevHash).append(ROW);
        add(sb, f.eventId());
        add(sb, f.occurredAt());
        add(sb, f.service());
        add(sb, f.module());
        add(sb, f.action());
        add(sb, f.entityType());
        add(sb, f.entityId());
        add(sb, f.entityLabel());
        add(sb, f.outcome());
        add(sb, f.sensitivity());
        add(sb, f.actorUserId());
        add(sb, f.actorName());
        add(sb, f.branchId());
        add(sb, f.ipAddress());
        add(sb, f.correlationId());
        add(sb, f.causedBy());
        add(sb, f.reason());
        add(sb, f.summary());
        add(sb, f.beforeJson());
        add(sb, f.afterJson());
        add(sb, f.metadataJson());
        return sha256(sb.toString());
    }

    private static void add(StringBuilder sb, Object v) {
        sb.append(v == null ? "" : v.toString()).append(FIELD);
    }

    public static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String hmac(String key, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
