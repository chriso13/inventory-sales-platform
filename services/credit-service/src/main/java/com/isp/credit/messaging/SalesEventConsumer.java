package com.isp.credit.messaging;

import com.isp.credit.service.CreditPurchaseService;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.RefundRequested;
import com.isp.messaging.events.Contracts.SaleAwaitingPayment;
import com.isp.messaging.events.Contracts.SaleCancelled;
import com.isp.messaging.events.Contracts.SaleCompleted;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** What a sale costs (to charge it to credit), when it is cancelled, and which products it contained. */
@Component
public class SalesEventConsumer {

    static final String CONSUMER = "credit-sales-events";

    private final CreditPurchaseService service;
    private final InboxService inbox;

    public SalesEventConsumer(CreditPurchaseService service, InboxService inbox) {
        this.service = service;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.SALES, groupId = CONSUMER)
    @Transactional
    public void onMessage(String message) {
        EventEnvelope e = Events.parse(message);
        switch (e.type()) {
            case EventTypes.SALE_AWAITING_PAYMENT -> {
                if (inbox.markProcessed(e.eventId(), CONSUMER)) {
                    var p = e.payloadAs(SaleAwaitingPayment.class);
                    service.openSale(p.saleId(), p.saleNumber(), p.customerId(), p.total(), p.branchId());
                }
            }
            case EventTypes.SALE_CANCELLED -> {
                if (inbox.markProcessed(e.eventId(), CONSUMER)) {
                    service.saleCancelled(e.payloadAs(SaleCancelled.class).saleId());
                }
            }
            case EventTypes.SALE_COMPLETED -> {
                if (inbox.markProcessed(e.eventId(), CONSUMER)) {
                    var p = e.payloadAs(SaleCompleted.class);
                    service.saleCompleted(p.saleId(), p.lines());
                }
            }
            case EventTypes.REFUND_REQUESTED -> {
                if (inbox.markProcessed(e.eventId(), CONSUMER)) {
                    var p = e.payloadAs(RefundRequested.class);
                    if (p.onCredit()) {                           // paid on credit: settled against the debt
                        service.returnForSale(p.saleId(), p.returnId(), p.amount());
                    }
                }
            }
            default -> { }
        }
    }
}
