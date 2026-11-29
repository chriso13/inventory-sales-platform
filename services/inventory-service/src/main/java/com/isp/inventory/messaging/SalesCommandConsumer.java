package com.isp.inventory.messaging;

import com.isp.inventory.service.ReservationService;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.StockCommitRequested;
import com.isp.messaging.events.Contracts.StockReleaseRequested;
import com.isp.messaging.events.Contracts.StockReservationRequested;
import com.isp.messaging.events.Contracts.StockReturnRequested;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Saga commands from sales-service (Phase 4). Events of other types on the topic are ignored. */
@Component
public class SalesCommandConsumer {

    private static final Logger log = LoggerFactory.getLogger(SalesCommandConsumer.class);
    static final String CONSUMER = "inventory-sales-commands";

    private final ReservationService reservations;
    private final InboxService inbox;

    public SalesCommandConsumer(ReservationService reservations, InboxService inbox) {
        this.reservations = reservations;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.SALES, groupId = CONSUMER)
    @Transactional
    public void onMessage(String message) {
        EventEnvelope event = Events.parse(message);
        switch (event.type()) {
            case EventTypes.STOCK_RESERVATION_REQUESTED, EventTypes.STOCK_COMMIT_REQUESTED,
                 EventTypes.STOCK_RELEASE_REQUESTED, EventTypes.STOCK_RETURN_REQUESTED -> handle(event);
            default -> log.debug("Ignoring event type {}", event.type());
        }
    }

    private void handle(EventEnvelope event) {
        if (!inbox.markProcessed(event.eventId(), CONSUMER)) {
            return;
        }
        switch (event.type()) {
            case EventTypes.STOCK_RESERVATION_REQUESTED -> {
                var c = event.payloadAs(StockReservationRequested.class);
                reservations.reserve(c.saleId(), c.branchId(), c.lines());
            }
            case EventTypes.STOCK_COMMIT_REQUESTED ->
                    reservations.commit(event.payloadAs(StockCommitRequested.class).saleId());
            case EventTypes.STOCK_RELEASE_REQUESTED ->
                    reservations.release(event.payloadAs(StockReleaseRequested.class).saleId());
            case EventTypes.STOCK_RETURN_REQUESTED -> {
                var c = event.payloadAs(StockReturnRequested.class);
                reservations.returnStock(c.saleId(), c.branchId(), c.refundId(), c.lines());
            }
            default -> { }
        }
    }
}
