package com.isp.payment.messaging;

import com.isp.payment.service.PaymentService;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.RefundRequested;
import com.isp.messaging.events.Contracts.SaleAwaitingPayment;
import com.isp.messaging.events.Contracts.SaleCancelled;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SalesEventConsumer {

    static final String CONSUMER = "payment-sales-events";

    private final PaymentService service;
    private final InboxService inbox;

    public SalesEventConsumer(PaymentService service, InboxService inbox) {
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
                    service.openAccount(p.saleId(), p.saleNumber(), p.customerId(), p.total(), p.branchId());
                }
            }
            case EventTypes.SALE_CANCELLED -> {
                if (inbox.markProcessed(e.eventId(), CONSUMER)) {
                    var p = e.payloadAs(SaleCancelled.class);
                    service.closeAccount(p.saleId(), "Sale " + p.reason());
                }
            }
            case EventTypes.REFUND_REQUESTED -> {
                if (inbox.markProcessed(e.eventId(), CONSUMER)) {
                    var p = e.payloadAs(RefundRequested.class);
                    if (!p.onCredit()) {                      // sales paid on credit are settled by credit-service
                        service.refundForReturn(p.saleId(), p.returnId(), p.amount(), p.reason());
                    }
                }
            }
            default -> { }
        }
    }
}
