package com.isp.audit.service;

import java.time.Instant;
import java.util.UUID;

/** Everything that goes into a row's hash, in the form it is stored (blank text is stored as null). */
public record AuditFields(UUID eventId, Instant occurredAt, String service, String module, String action,
                          String entityType, String entityId, String entityLabel, String outcome,
                          String sensitivity, String actorUserId, String actorName, UUID branchId,
                          String ipAddress, String correlationId, UUID causedBy, String reason, String summary,
                          String beforeJson, String afterJson, String metadataJson) {
}
