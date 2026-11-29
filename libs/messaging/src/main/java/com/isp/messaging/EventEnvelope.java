package com.isp.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/** Wire format of every Kafka message. {@code eventId} is the idempotency key for consumers. */
public record EventEnvelope(UUID eventId, String type, int version, Instant occurredAt,
                            String aggregateId, JsonNode payload) {

    public <T> T payloadAs(Class<T> type) {
        try {
            return Events.MAPPER.treeToValue(payload, type);
        } catch (JsonProcessingException e) {
            throw new MalformedEventException("Cannot read payload of " + this.type, e);
        }
    }
}
