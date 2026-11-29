package com.isp.credit.messaging;

import com.isp.credit.domain.CustomerRef;
import com.isp.credit.repo.CustomerRefRepository;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.CustomerSnapshot;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Keeps a copy of the customers (name, email) so credit accounts can be shown and opened without calling out. */
@Component
public class CustomerEventConsumer {

    static final String CONSUMER = "credit-customer-events";

    private final CustomerRefRepository customers;
    private final InboxService inbox;

    public CustomerEventConsumer(CustomerRefRepository customers, InboxService inbox) {
        this.customers = customers;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.CUSTOMER, groupId = CONSUMER)
    @Transactional
    public void onMessage(String message) {
        EventEnvelope e = Events.parse(message);
        boolean relevant = EventTypes.CUSTOMER_CREATED.equals(e.type()) || EventTypes.CUSTOMER_UPDATED.equals(e.type());
        if (!relevant || !inbox.markProcessed(e.eventId(), CONSUMER)) {
            return;
        }
        CustomerSnapshot s = e.payloadAs(CustomerSnapshot.class);
        CustomerRef c = customers.findById(s.customerId()).orElseGet(CustomerRef::new);
        c.setCustomerId(s.customerId());
        c.setCustomerNumber(s.customerNumber());
        c.setDisplayName(s.displayName());
        c.setEmail(s.email());
        c.setActive(s.active());
        customers.save(c);
    }
}
