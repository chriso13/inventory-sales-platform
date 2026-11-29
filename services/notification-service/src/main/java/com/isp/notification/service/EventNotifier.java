package com.isp.notification.service;

import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTypes;
import com.isp.messaging.events.Contracts.CreditAccountEvent;
import com.isp.messaging.events.Contracts.CreditLimitAlert;
import com.isp.messaging.events.Contracts.CreditPaymentEvent;
import com.isp.messaging.events.Contracts.CreditPaymentReminder;
import com.isp.messaging.events.Contracts.CreditPurchaseEvent;
import com.isp.notification.domain.NotificationType;
import com.isp.notification.service.EmailTemplates.Content;
import java.util.UUID;
import com.isp.messaging.events.Contracts.CustomerSnapshot;
import com.isp.messaging.events.Contracts.LowStockDetected;
import com.isp.messaging.events.Contracts.RefundCompleted;
import com.isp.messaging.events.Contracts.ReportReady;
import com.isp.messaging.events.Contracts.SaleCompleted;
import com.isp.notification.config.NotificationProperties;
import com.isp.notification.domain.Draft;
import com.isp.notification.repo.ContactStore;
import com.isp.notification.repo.NotificationQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** What each business event means for email. Called inside the consumer's transaction, so it must be repeatable. */
@Service
public class EventNotifier {

    private static final Logger log = LoggerFactory.getLogger(EventNotifier.class);

    private final NotificationFactory factory;
    private final NotificationQueue queue;
    private final ContactStore contacts;
    private final UserDirectory users;
    private final NotificationProperties props;
    private final CreditEmails creditEmails;

    public EventNotifier(NotificationFactory factory, NotificationQueue queue, ContactStore contacts,
                         UserDirectory users, NotificationProperties props, CreditEmails creditEmails) {
        this.creditEmails = creditEmails;
        this.factory = factory;
        this.queue = queue;
        this.contacts = contacts;
        this.users = users;
        this.props = props;
    }

    /** Every recipient of the report gets an email with the PDF and Excel attached. */
    public void reportReady(EventEnvelope e) {
        if (stale(e)) {
            return;
        }
        ReportReady r = e.payloadAs(ReportReady.class);
        int n = enqueueAll(factory.report(r));
        log.info("Report '{}' : {} email(s) queued", r.title(), n);
    }

    /** Everyone allowed to adjust stock is told. */
    public void lowStock(EventEnvelope e) {
        if (stale(e)) {
            return;
        }
        LowStockDetected low = e.payloadAs(LowStockDetected.class);
        List<Draft> drafts = factory.lowStock(low, e.eventId(), users.withPermission(props.getLowStockPermission()));
        enqueueAll(drafts);
    }

    public void customer(EventEnvelope e) {
        CustomerSnapshot c = e.payloadAs(CustomerSnapshot.class);
        contacts.upsertCustomer(c.customerId(), c.displayName(), c.email(), c.active());
    }

    /** Remembers who bought (needed later for refunds) and emails the receipt when the customer has an address. */
    public void saleCompleted(EventEnvelope e) {
        SaleCompleted s = e.payloadAs(SaleCompleted.class);
        if (s.customerId() == null) {
            return;   // walk-in customer: no one to write to
        }
        contacts.saveSale(s.saleId(), s.customerId(), s.saleNumber());
        if (!props.getReceipts().isEnabled() || stale(e)) {
            return;
        }
        contacts.customer(s.customerId())
                .filter(c -> c.active() && c.email() != null && !c.email().isBlank())
                .ifPresent(c -> queue.enqueue(factory.receipt(s, c.name(), c.email())));
    }

    public void refundCompleted(EventEnvelope e) {
        RefundCompleted r = e.payloadAs(RefundCompleted.class);
        if (!props.getReceipts().isEnabled() || !props.getReceipts().isRefunds() || stale(e)) {
            return;
        }
        contacts.sale(r.saleId()).flatMap(s -> contacts.customer(s.customerId())
                        .filter(c -> c.email() != null && !c.email().isBlank())
                        .map(c -> factory.refund(r.returnId(), s.saleNumber(), r.amount(), c.name(), c.email())))
                .ifPresent(queue::enqueue);
    }

    // ------------------------------------------------------------------ customer credit
    /** Customer emails (purchase, repayment, reminder) and staff alerts (limit reached, suspension, failed payment). */
    public void credit(EventEnvelope e) {
        if (!props.getCredit().isEnabled() || stale(e)) {
            return;
        }
        String id = e.eventId().toString();
        switch (e.type()) {
            case EventTypes.CREDIT_PURCHASE_APPROVED -> {
                var p = e.payloadAs(CreditPurchaseEvent.class);
                toCustomer(p.customerId(), id, (name, lang) -> creditEmails.purchase(p, name, lang));
            }
            case EventTypes.CREDIT_PAYMENT_RECEIVED -> {
                var p = e.payloadAs(CreditPaymentEvent.class);
                toCustomer(p.customerId(), id, (name, lang) -> creditEmails.paymentReceived(p, name, lang));
            }
            case EventTypes.CREDIT_PAYMENT_FAILED -> {
                var p = e.payloadAs(CreditPaymentEvent.class);
                toCustomer(p.customerId(), id, (name, lang) -> creditEmails.paymentFailed(p, name, lang, false));
                toManagers(id, (name, lang) -> creditEmails.paymentFailed(p, name, lang, true));
            }
            case EventTypes.CREDIT_LIMIT_ALERT -> {
                var a = e.payloadAs(CreditLimitAlert.class);
                toCustomer(a.customerId(), id, (name, lang) -> creditEmails.limitAlert(a, name, lang, false));
                toManagers(id, (name, lang) -> creditEmails.limitAlert(a, name, lang, true));
            }
            case EventTypes.CREDIT_ACCOUNT_SUSPENDED -> {
                var a = e.payloadAs(CreditAccountEvent.class);
                toCustomer(a.customerId(), id, (name, lang) -> creditEmails.account("suspended", a, name, lang, false));
                toManagers(id, (name, lang) -> creditEmails.account("suspended", a, name, lang, true));
            }
            case EventTypes.CREDIT_ACCOUNT_REACTIVATED -> {
                var a = e.payloadAs(CreditAccountEvent.class);
                toCustomer(a.customerId(), id, (name, lang) -> creditEmails.account("reactivated", a, name, lang, false));
            }
            case EventTypes.CREDIT_PAYMENT_REMINDER -> {
                var r = e.payloadAs(CreditPaymentReminder.class);
                toCustomer(r.customerId(), id, (name, lang) -> creditEmails.reminder(r, name, lang));
            }
            default -> { }
        }
    }

    private interface Builder {
        Content build(String recipientName, String language);
    }

    private void toCustomer(UUID customerId, String relatedId, Builder b) {
        if (customerId == null) {
            return;
        }
        contacts.customer(customerId).filter(c -> c.active() && c.email() != null && !c.email().isBlank())
                .ifPresent(c -> {
                    String lang = props.getDefaultLanguage();
                    Content content = b.build(c.name(), lang);
                    queue.enqueue(new Draft(NotificationType.CREDIT, c.email(), c.name(), lang, content.subject(),
                            content.html(), content.text(), null, relatedId));
                });
    }

    private void toManagers(String relatedId, Builder b) {
        for (var u : users.withPermission(props.getCredit().getManagerPermission())) {
            if (u.email() == null || u.email().isBlank()) {
                continue;
            }
            String lang = "fr".equalsIgnoreCase(u.language()) ? "fr" : "en";
            String name = u.fullName() != null ? u.fullName() : u.username();
            Content content = b.build(name, lang);
            queue.enqueue(new Draft(NotificationType.CREDIT, u.email(), name, lang, content.subject(), content.html(),
                    content.text(), null, relatedId));
        }
    }

    /** True for old events (history replayed after a first start or a long stop): nobody wants a month-old receipt. */
    private boolean stale(EventEnvelope e) {
        boolean old = e.occurredAt() != null
                && e.occurredAt().isBefore(Instant.now().minus(props.getMaxEventAgeHours(), ChronoUnit.HOURS));
        if (old) {
            log.info("Event {} ({}) is older than {} hours: no email", e.eventId(), e.type(), props.getMaxEventAgeHours());
        }
        return old;
    }

    private int enqueueAll(List<Draft> drafts) {
        int n = 0;
        for (Draft d : drafts) {
            if (queue.enqueue(d)) {
                n++;
            }
        }
        return n;
    }
}
