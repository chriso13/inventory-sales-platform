package com.isp.messaging.audit;

import com.isp.common.audit.CurrentActor;
import com.isp.common.web.AccessDeniedListener;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.AccessDeniedException;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Writes a DENIED / SECURITY audit line when someone signed in is refused an action. Written in its own transaction
 * (the request's one is gone or rolled back). Repeats by the same user on the same endpoint within a minute are
 * skipped so a stuck button or a script cannot flood the trail.
 */
public class AccessDeniedAudit implements AccessDeniedListener {

    private static final long QUIET_MS = 60_000;
    private static final int MAX_TRACKED = 5_000;

    private static final Map<String, String> MODULES = Map.ofEntries(
            Map.entry("sales", "SALES"), Map.entry("payments", "PAYMENT"), Map.entry("registers", "REGISTER"),
            Map.entry("credits", "CREDIT"), Map.entry("receivables", "CREDIT"),
            Map.entry("purchase-orders", "PURCHASING"), Map.entry("payables", "PURCHASING"),
            Map.entry("suppliers", "PURCHASING"), Map.entry("products", "PRODUCT"), Map.entry("categories", "PRODUCT"),
            Map.entry("inventory", "INVENTORY"), Map.entry("customers", "CUSTOMER"), Map.entry("users", "USER"),
            Map.entry("roles", "ROLE"), Map.entry("branches", "BRANCH"), Map.entry("reports", "REPORT"),
            Map.entry("audit", "AUDIT"), Map.entry("auth", "AUTH"));

    private final AuditClient audit;
    private final Map<String, Long> lastSeen = new ConcurrentHashMap<>();

    public AccessDeniedAudit(AuditClient audit) {
        this.audit = audit;
    }

    @Override
    public void onDenied(HttpServletRequest request, AccessDeniedException exception) {
        String path = request.getRequestURI();
        String method = request.getMethod();
        CurrentActor actor = CurrentActor.get();
        String who = actor.userId() == null ? "anonymous" : actor.userId();
        String key = who + "|" + method + "|" + path;
        long now = System.currentTimeMillis();
        Long previous = lastSeen.get(key);
        if (previous != null && now - previous < QUIET_MS) {
            return;
        }
        if (lastSeen.size() > MAX_TRACKED) {
            lastSeen.entrySet().removeIf(e -> now - e.getValue() > QUIET_MS);
        }
        lastSeen.put(key, now);

        AuditEvent.Builder b = AuditEvent.builder(module(path), "ACCESS_DENIED")
                .sensitivity(AuditEvent.SECURITY)
                .outcome(AuditEvent.DENIED)
                .entity("ENDPOINT", null, method + " " + path)
                .branch(actor.branchId())
                .ip(actor.ip())
                .correlation(actor.correlationId())
                .summary("Refused: " + method + " " + path)
                .reason("The signed-in user does not have the permission this action needs")
                .meta("method", method)
                .meta("path", path);
        if (actor.userId() == null) {
            b.actor(null, "Unknown");
        } else {
            b.actor(actor.userId(), actor.name());
        }
        audit.recordSeparately(b.build());
    }

    static String module(String path) {
        String p = path == null ? "" : path;
        int i = p.indexOf("/api/v1/");
        if (i >= 0) {
            p = p.substring(i + "/api/v1/".length());
        }
        int slash = p.indexOf('/');
        String first = slash < 0 ? p : p.substring(0, slash);
        if (first.isBlank()) {
            return "SECURITY";
        }
        return MODULES.getOrDefault(first, first.toUpperCase(java.util.Locale.ROOT).replace('-', '_'));
    }
}
