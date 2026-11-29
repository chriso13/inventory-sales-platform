package com.isp.messaging.audit;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One line of the audit trail, as sent to the audit-service (event type {@code audit.event} on audit.events).
 * Build it with {@link #builder(String, String)}; nothing here is ever edited afterwards, the audit-service
 * only appends.
 *
 * @param module      functional area: AUTH, USER, ROLE, BRANCH, PRODUCT, INVENTORY, SALES, PAYMENT, CREDIT ...
 * @param action      what happened: LOGIN, LOGIN_FAILED, CREATE, UPDATE, DELETE, ROLE_CHANGED ...
 * @param outcome     SUCCESS, FAILURE or DENIED
 * @param sensitivity GENERAL, INVENTORY, FINANCIAL or SECURITY (decides who may read the line)
 * @param before      old values (only the fields that changed), may be null
 * @param after       new values (only the fields that changed), may be null
 */
public record AuditEvent(String service, String module, String action, String entityType, String entityId,
                         String entityLabel, String outcome, String sensitivity, String actorUserId,
                         String actorName, UUID branchId, String ipAddress, String correlationId, UUID causedBy,
                         String reason, String summary, Map<String, Object> before, Map<String, Object> after,
                         Map<String, Object> metadata, Instant occurredAt) {

    public static final String SUCCESS = "SUCCESS";
    public static final String FAILURE = "FAILURE";
    public static final String DENIED = "DENIED";

    public static final String GENERAL = "GENERAL";
    public static final String INVENTORY = "INVENTORY";
    public static final String FINANCIAL = "FINANCIAL";
    public static final String SECURITY = "SECURITY";

    public static Builder builder(String module, String action) {
        return new Builder(module, action);
    }

    public static final class Builder {
        private final String module;
        private final String action;
        private String entityType;
        private String entityId;
        private String entityLabel;
        private String outcome = SUCCESS;
        private String sensitivity = GENERAL;
        private String actorUserId;
        private String actorName;
        private UUID branchId;
        private String ipAddress;
        private String correlationId;
        private UUID causedBy;
        private String reason;
        private String summary;
        private Map<String, Object> before;
        private Map<String, Object> after;
        private final Map<String, Object> metadata = new LinkedHashMap<>();

        private Builder(String module, String action) {
            this.module = module;
            this.action = action;
        }

        public Builder entity(String type, Object id, String label) {
            this.entityType = type;
            this.entityId = id == null ? null : id.toString();
            this.entityLabel = label;
            return this;
        }

        public Builder outcome(String value) { this.outcome = value; return this; }
        public Builder sensitivity(String value) { this.sensitivity = value; return this; }
        public Builder actor(String userId, String name) { this.actorUserId = userId; this.actorName = name; return this; }
        public Builder branch(UUID value) { this.branchId = value; return this; }
        public Builder ip(String value) { this.ipAddress = value; return this; }
        public Builder correlation(String value) { this.correlationId = value; return this; }
        public Builder causedBy(UUID value) { this.causedBy = value; return this; }
        public Builder reason(String value) { this.reason = value; return this; }
        public Builder summary(String value) { this.summary = value; return this; }
        public Builder before(Map<String, Object> value) { this.before = value; return this; }
        public Builder after(Map<String, Object> value) { this.after = value; return this; }
        public Builder meta(String key, Object value) {
            if (value != null) {
                this.metadata.put(key, value);
            }
            return this;
        }

        /** The service name is filled in by {@link AuditClient}. */
        public AuditEvent build() {
            return new AuditEvent(null, module, action, entityType, entityId, entityLabel, outcome, sensitivity,
                    actorUserId, actorName, branchId, ipAddress, correlationId, causedBy, reason, summary,
                    before, after, metadata.isEmpty() ? null : metadata, Instant.now());
        }
    }
}
