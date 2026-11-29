package com.isp.reporting.messaging;

import com.isp.reporting.repo.FactsStore;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.PaymentStatusChanged;
import com.isp.messaging.events.Contracts.SaleCompleted;
import com.isp.messaging.events.Contracts.SaleReturned;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Builds the reporting read model from sales and payment events. */
@Component
public class FactsConsumer {

    private final FactsStore facts;
    private final InboxService inbox;

    public FactsConsumer(FactsStore facts, InboxService inbox) {
        this.facts = facts;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.SALES, groupId = "reporting-sales-events")
    @Transactional
    public void onSales(String message) {
        EventEnvelope e = Events.parse(message);
        boolean completed = EventTypes.SALE_COMPLETED.equals(e.type());
        boolean returned = EventTypes.SALE_RETURNED.equals(e.type());
        if ((!completed && !returned) || !inbox.markProcessed(e.eventId(), "reporting-sales-events")) {
            return;
        }
        if (completed) {
            facts.recordSale(e.payloadAs(SaleCompleted.class));
        } else {
            facts.recordReturn(e.payloadAs(SaleReturned.class));
        }
    }

    @KafkaListener(topics = EventTopics.PAYMENT, groupId = "reporting-payment-events")
    @Transactional
    public void onPayment(String message) {
        EventEnvelope e = Events.parse(message);
        if (!EventTypes.PAYMENT_STATUS_CHANGED.equals(e.type())
                || !inbox.markProcessed(e.eventId(), "reporting-payment-events")) {
            return;
        }
        PaymentStatusChanged p = e.payloadAs(PaymentStatusChanged.class);
        if ("SUCCEEDED".equals(p.status())) {
            facts.recordPayment(p);
        }
    }
}
