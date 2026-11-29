package com.isp.customer.messaging;

import com.isp.customer.repo.CustomerRepository;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.SaleCompleted;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Updates lifetime statistics when a sale for a registered customer completes. */
@Component
public class SaleEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(SaleEventConsumer.class);
    static final String CONSUMER = "customer-sale-events";

    private final CustomerRepository customers;
    private final InboxService inbox;

    public SaleEventConsumer(CustomerRepository customers, InboxService inbox) {
        this.customers = customers;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.SALES, groupId = CONSUMER)
    @Transactional
    public void onMessage(String message) {
        EventEnvelope event = Events.parse(message);
        if (!EventTypes.SALE_COMPLETED.equals(event.type())) {
            return;
        }
        if (!inbox.markProcessed(event.eventId(), CONSUMER)) {
            return;
        }
        SaleCompleted sale = event.payloadAs(SaleCompleted.class);
        if (sale.customerId() == null) {
            return;                                            // walk-in customer
        }
        customers.findById(sale.customerId()).ifPresentOrElse(
                c -> c.recordPurchase(sale.total(), sale.completedAt()),
                () -> log.warn("SaleCompleted for unknown customer {}", sale.customerId()));
    }
}
