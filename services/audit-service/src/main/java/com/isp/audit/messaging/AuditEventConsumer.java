package com.isp.audit.messaging;

import com.isp.audit.service.AuditWriter;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.MalformedEventException;
import com.isp.messaging.audit.AuditEvent;
import com.isp.messaging.events.Contracts.AuditRecorded;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Receives every audit line. A line that cannot be understood is parked in audit_quarantine (never lost, never
 * blocking the lines behind it). A database problem is not caught here: Kafka retries, then parks it on the DLT.
 */
@Component
public class AuditEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(AuditEventConsumer.class);
    static final String CONSUMER = "audit-service";

    private final AuditWriter writer;
    private final JdbcTemplate jdbc;

    public AuditEventConsumer(AuditWriter writer, JdbcTemplate jdbc) {
        this.writer = writer;
        this.jdbc = jdbc;
    }

    @KafkaListener(topics = EventTopics.AUDIT, groupId = CONSUMER)
    public void onMessage(String message) {
        try {
            EventEnvelope envelope = Events.parse(message);
            AuditEvent event = switch (envelope.type()) {
                case EventTypes.AUDIT_EVENT -> envelope.payloadAs(AuditEvent.class);
                case EventTypes.AUDIT_RECORDED -> fromLegacy(envelope.payloadAs(AuditRecorded.class));
                default -> null;
            };
            if (event != null) {
                writer.append(envelope.eventId(), event);
            }
        } catch (MalformedEventException | IllegalArgumentException e) {
            quarantine(message, e);
        }
    }

    /** The older, smaller audit message some services already send. */
    static AuditEvent fromLegacy(AuditRecorded r) {
        String module = r.service() == null ? "UNKNOWN" : r.service().replace("-service", "").toUpperCase(Locale.ROOT);
        return new AuditEvent(r.service(), module, r.action(), r.entityType(), r.entityId(), null, AuditEvent.SUCCESS,
                AuditEvent.INVENTORY, null, r.performedBy(), r.branchId(), null, null, null, null, r.details(),
                null, null, null, r.occurredAt());
    }

    private void quarantine(String message, Exception e) {
        log.warn("Audit message parked in quarantine: {}", e.getMessage());
        jdbc.update("insert into audit_quarantine (raw_message, error) values (?, ?)", message,
                String.valueOf(e.getMessage()));
    }
}
