package com.isp.messaging;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.UUID;

/**
 * Transactional outbox: the event row is inserted in the SAME database transaction as the business change.
 * OutboxPublisher later forwards it to Kafka, so state change and event can never diverge.
 */
public class OutboxService {

    private final JdbcTemplate jdbc;

    public OutboxService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID publish(String topic, String aggregateId, String type, Object payload) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("OutboxService.publish must be called inside a transaction");
        }
        UUID id = UUID.randomUUID();
        EventEnvelope envelope = new EventEnvelope(id, type, 1, Instant.now(), aggregateId,
                Events.MAPPER.valueToTree(payload));
        jdbc.update("insert into outbox_events (id, topic, event_key, event_type, payload) values (?, ?, ?, ?, ?)",
                id, topic, aggregateId, type, Events.toJson(envelope));
        return id;
    }
}
