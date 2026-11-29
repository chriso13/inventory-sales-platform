package com.isp.messaging.audit;

import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Hands an audit line to the audit-service through the transactional outbox.
 * <ul>
 *   <li>{@link #record} joins the business transaction: the change and its audit line are saved together or not at all.</li>
 *   <li>{@link #recordSeparately} writes in its own transaction, so a refused or failed action is still audited
 *       even though the business transaction rolls back.</li>
 * </ul>
 */
public class AuditClient {

    private final OutboxService outbox;
    private final TransactionTemplate separate;
    private final String service;

    public AuditClient(OutboxService outbox, PlatformTransactionManager tm, String service) {
        this.outbox = outbox;
        this.separate = new TransactionTemplate(tm);
        this.separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.service = service;
    }

    /** Must run inside the business transaction (a read-only call outside one is refused by the outbox). */
    public UUID record(AuditEvent e) {
        return outbox.publish(EventTopics.AUDIT, key(e), EventTypes.AUDIT_EVENT, prepare(e));
    }

    /** Own transaction. Never lets an audit problem break the caller. */
    public void recordSeparately(AuditEvent e) {
        try {
            separate.executeWithoutResult(s -> outbox.publish(EventTopics.AUDIT, key(e), EventTypes.AUDIT_EVENT, prepare(e)));
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger(AuditClient.class).error("Audit line could not be saved: {} {}", e.module(), e.action(), ex);
        }
    }

    /** Joins the current transaction when there is one, otherwise starts its own. */
    public void recordAnywhere(AuditEvent e) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            record(e);
        } else {
            recordSeparately(e);
        }
    }

    private static String key(AuditEvent e) {
        String k = e.entityType() == null ? e.module() : e.entityType() + ":" + e.entityId();
        return k.length() > 100 ? k.substring(0, 100) : k;
    }

    private AuditEvent prepare(AuditEvent e) {
        return new AuditEvent(service, e.module(), e.action(), e.entityType(), e.entityId(),
                AuditSanitizer.text(e.entityLabel(), 200), e.outcome(), e.sensitivity(), e.actorUserId(),
                AuditSanitizer.text(e.actorName(), 200), e.branchId(), e.ipAddress(), e.correlationId(),
                e.causedBy(), AuditSanitizer.text(e.reason(), 1000), AuditSanitizer.text(e.summary(), 1000),
                AuditSanitizer.clean(e.before()), AuditSanitizer.clean(e.after()), AuditSanitizer.clean(e.metadata()),
                e.occurredAt());
    }
}
