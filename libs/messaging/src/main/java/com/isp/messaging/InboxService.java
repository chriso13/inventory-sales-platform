package com.isp.messaging;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/**
 * Idempotent consumer support. Call inside the same transaction as the business effect:
 * {@code if (!inbox.markProcessed(event.eventId(), "my-service")) return;}
 */
public class InboxService {

    private final JdbcTemplate jdbc;

    public InboxService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if this is the first time the event is seen by this consumer. */
    public boolean markProcessed(UUID eventId, String consumer) {
        return jdbc.update("insert into processed_events (event_id, consumer) values (?, ?) on conflict do nothing",
                eventId, consumer) == 1;
    }
}
