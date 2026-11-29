package com.isp.inventory.messaging;

import com.isp.inventory.service.StockService;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.GoodsReceived;
import com.isp.messaging.events.Contracts.GoodsReceivedLine;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Goods received against a purchase order go into the receiving branch's stock at the converted cost (the average
 * cost is updated). Idempotent. If the stock row is not there yet (the product event is still on its way) the
 * message fails and is retried, then ends in the dead-letter topic.
 */
@Component
public class PurchasingEventConsumer {

    static final String CONSUMER = "inventory-purchasing-events";

    private final StockService stock;
    private final InboxService inbox;

    public PurchasingEventConsumer(StockService stock, InboxService inbox) {
        this.stock = stock;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.PURCHASING, groupId = CONSUMER)
    @Transactional
    public void onMessage(String message) {
        EventEnvelope e = Events.parse(message);
        if (!EventTypes.GOODS_RECEIVED.equals(e.type()) || !inbox.markProcessed(e.eventId(), CONSUMER)) {
            return;
        }
        GoodsReceived g = e.payloadAs(GoodsReceived.class);
        String reference = g.receiptNumber() + " / " + g.poNumber();
        for (GoodsReceivedLine l : g.lines()) {
            stock.stockIn(g.branchId(), l.productId(), l.quantity(), l.unitCost(), reference, g.receivedBy());
        }
    }
}
