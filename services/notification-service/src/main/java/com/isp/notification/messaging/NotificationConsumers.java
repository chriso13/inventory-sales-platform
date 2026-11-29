package com.isp.notification.messaging;

import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.notification.service.EventNotifier;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Listens to the events that lead to an email. Each event is handled once (inbox) in one transaction. */
@Component
public class NotificationConsumers {

    private final EventNotifier notifier;
    private final InboxService inbox;

    public NotificationConsumers(EventNotifier notifier, InboxService inbox) {
        this.notifier = notifier;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.REPORT, groupId = "notification-report-events")
    @Transactional
    public void onReport(String message) {
        EventEnvelope e = Events.parse(message);
        if (EventTypes.REPORT_READY.equals(e.type()) && inbox.markProcessed(e.eventId(), "notification-report-events")) {
            notifier.reportReady(e);
        }
    }

    @KafkaListener(topics = EventTopics.INVENTORY, groupId = "notification-inventory-events")
    @Transactional
    public void onInventory(String message) {
        EventEnvelope e = Events.parse(message);
        if (EventTypes.LOW_STOCK_DETECTED.equals(e.type())
                && inbox.markProcessed(e.eventId(), "notification-inventory-events")) {
            notifier.lowStock(e);
        }
    }

    @KafkaListener(topics = EventTopics.CUSTOMER, groupId = "notification-customer-events")
    @Transactional
    public void onCustomer(String message) {
        EventEnvelope e = Events.parse(message);
        boolean relevant = EventTypes.CUSTOMER_CREATED.equals(e.type()) || EventTypes.CUSTOMER_UPDATED.equals(e.type());
        if (relevant && inbox.markProcessed(e.eventId(), "notification-customer-events")) {
            notifier.customer(e);
        }
    }

    @KafkaListener(topics = EventTopics.SALES, groupId = "notification-sales-events")
    @Transactional
    public void onSales(String message) {
        EventEnvelope e = Events.parse(message);
        if (EventTypes.SALE_COMPLETED.equals(e.type()) && inbox.markProcessed(e.eventId(), "notification-sales-events")) {
            notifier.saleCompleted(e);
        }
    }

    @KafkaListener(topics = EventTopics.PAYMENT, groupId = "notification-payment-events")
    @Transactional
    public void onPayment(String message) {
        EventEnvelope e = Events.parse(message);
        if (EventTypes.REFUND_COMPLETED.equals(e.type())
                && inbox.markProcessed(e.eventId(), "notification-payment-events")) {
            notifier.refundCompleted(e);
        }
    }

    @KafkaListener(topics = EventTopics.CREDIT, groupId = "notification-credit-events")
    @Transactional
    public void onCredit(String message) {
        EventEnvelope e = Events.parse(message);
        if (e.type() != null && e.type().startsWith("credit.")
                && inbox.markProcessed(e.eventId(), "notification-credit-events")) {
            notifier.credit(e);
        }
    }
}
