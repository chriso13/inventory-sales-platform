package com.isp.messaging;

import com.isp.messaging.events.Contracts.StockLine;
import com.isp.messaging.events.Contracts.StockReservationRequested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EventsTest {

    @Test
    void envelopeRoundTripKeepsPayload() {
        UUID saleId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        var payload = new StockReservationRequested(saleId, List.of(new StockLine(productId, 3)));
        var envelope = new EventEnvelope(UUID.randomUUID(), EventTypes.STOCK_RESERVATION_REQUESTED, 1,
                Instant.now(), saleId.toString(), Events.MAPPER.valueToTree(payload));

        EventEnvelope parsed = Events.parse(Events.toJson(envelope));
        StockReservationRequested read = parsed.payloadAs(StockReservationRequested.class);

        assertThat(parsed.type()).isEqualTo("StockReservationRequested");
        assertThat(read.saleId()).isEqualTo(saleId);
        assertThat(read.lines()).containsExactly(new StockLine(productId, 3));
    }

    @Test
    void garbageIsRejectedAsMalformed() {
        assertThrows(MalformedEventException.class, () -> Events.parse("not json"));
    }
}
