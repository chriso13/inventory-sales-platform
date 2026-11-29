package com.isp.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Polls unpublished outbox rows and sends them to Kafka (at-least-once; consumers are idempotent).
 * FOR UPDATE SKIP LOCKED lets several instances run safely. The event key keeps per-aggregate ordering.
 */
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final int batchSize;

    public OutboxPublisher(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka,
                           PlatformTransactionManager transactionManager, int batchSize) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.tx = new TransactionTemplate(transactionManager);
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${messaging.outbox.poll-ms:1000}")
    public void publishPending() {
        tx.executeWithoutResult(status -> {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select id, topic, event_key, payload from outbox_events "
                            + "where published_at is null order by seq limit ? for update skip locked", batchSize);
            for (Map<String, Object> row : rows) {
                UUID id = (UUID) row.get("id");
                try {
                    kafka.send((String) row.get("topic"), (String) row.get("event_key"), (String) row.get("payload"))
                            .get(5, TimeUnit.SECONDS);
                    jdbc.update("update outbox_events set published_at = now() where id = ?", id);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception e) {
                    log.warn("Outbox publish failed for event {}: {}", id, e.toString());
                    String msg = e.toString();
                    jdbc.update("update outbox_events set attempts = attempts + 1, last_error = ? where id = ?",
                            msg.substring(0, Math.min(msg.length(), 500)), id);
                    break;   // keep ordering: retry from this event on the next poll
                }
            }
        });
    }
}
