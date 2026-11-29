package com.isp.notification.service;

import com.isp.messaging.EventTypes;
import com.isp.messaging.events.Contracts.CustomerSnapshot;
import com.isp.messaging.events.Contracts.LowStockDetected;
import com.isp.messaging.events.Contracts.RefundCompleted;
import com.isp.messaging.events.Contracts.ReportFileInfo;
import com.isp.messaging.events.Contracts.ReportReady;
import com.isp.messaging.events.Contracts.ReportRecipient;
import com.isp.messaging.events.Contracts.SaleCompleted;
import com.isp.messaging.events.Contracts.SaleCompletedLine;
import com.isp.notification.config.NotificationProperties;
import com.isp.notification.domain.Draft;
import com.isp.notification.domain.NotificationType;
import com.isp.notification.repo.ContactStore;
import com.isp.notification.repo.ContactStore.CustomerContact;
import com.isp.notification.repo.ContactStore.SaleCustomer;
import com.isp.notification.repo.NotificationQueue;
import com.isp.notification.service.UserDirectory.UserContact;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EventNotifierTest {

    NotificationQueue queue = mock(NotificationQueue.class);
    ContactStore contacts = mock(ContactStore.class);
    UserDirectory users = mock(UserDirectory.class);
    NotificationProperties props = new NotificationProperties();
    EventNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new EventNotifier(new NotificationFactory(TestData.templates(), props), queue, contacts, users, props);
        when(queue.enqueue(any())).thenReturn(true);
    }

    private static SaleCompleted sale(UUID customerId) {
        return new SaleCompleted(UUID.randomUUID(), "S-1", customerId, new BigDecimal("10.00"), BigDecimal.ZERO,
                new BigDecimal("0.70"), new BigDecimal("10.70"), "c", Instant.now(), List.of(new SaleCompletedLine(
                UUID.randomUUID(), "A", "Pen", 1, new BigDecimal("10.00"), new BigDecimal("4.00"))));
    }

    @Test
    void reportReadyQueuesOneEmailPerRecipientWithAttachments() {
        var r = new ReportReady(UUID.randomUUID(), "MONTHLY", "2026-02-01", "2026-02-28", "t", "en",
                List.of(new ReportRecipient("u1", "Ann", "ann@x.com", "fr"), new ReportRecipient(null, "Bob", "bob@x.com", "en")),
                List.of(new ReportFileInfo("PDF", "a.pdf", 1), new ReportFileInfo("XLSX", "a.xlsx", 2)), Map.of());
        notifier.reportReady(TestData.envelope(EventTypes.REPORT_READY, r, Instant.now()));
        ArgumentCaptor<Draft> drafts = ArgumentCaptor.forClass(Draft.class);
        verify(queue, times(2)).enqueue(drafts.capture());
        assertThat(drafts.getAllValues()).extracting(Draft::language).containsExactly("fr", "en");
        assertThat(drafts.getAllValues().get(0).attachments())
                .contains("/internal/reports/" + r.reportId() + "/files/pdf").contains("/files/xlsx");
        assertThat(drafts.getAllValues().get(0).relatedId()).isEqualTo(r.reportId().toString());
    }

    @Test
    void oldEventsNeverBecomeEmails() {
        var r = new ReportReady(UUID.randomUUID(), "WEEKLY", "2026-02-02", "2026-02-08", "t", "en",
                List.of(new ReportRecipient(null, "Ann", "ann@x.com", "en")), List.of(), Map.of());
        notifier.reportReady(TestData.envelope(EventTypes.REPORT_READY, r, Instant.now().minus(3, ChronoUnit.DAYS)));
        notifier.saleCompleted(TestData.envelope(EventTypes.SALE_COMPLETED, sale(UUID.randomUUID()),
                Instant.now().minus(3, ChronoUnit.DAYS)));
        verifyNoInteractions(queue);
    }

    @Test
    void lowStockGoesToUsersWithAnEmailAddress() {
        when(users.withPermission("INVENTORY_ADJUST")).thenReturn(List.of(
                new UserContact(UUID.randomUUID(), "ann", "Ann", "ann@x.com", "en"),
                new UserContact(UUID.randomUUID(), "bob", "Bob", null, "en")));
        notifier.lowStock(TestData.envelope(EventTypes.LOW_STOCK_DETECTED,
                new LowStockDetected(UUID.randomUUID(), "S", "Pen", 1, 5), Instant.now()));
        verify(queue, times(1)).enqueue(any());
    }

    @Test
    void receiptIsSentWhenTheCustomerHasAnEmail() {
        UUID customer = UUID.randomUUID();
        when(contacts.customer(customer)).thenReturn(Optional.of(new CustomerContact(customer, "Mary", "mary@x.com", true)));
        SaleCompleted s = sale(customer);
        notifier.saleCompleted(TestData.envelope(EventTypes.SALE_COMPLETED, s, Instant.now()));
        verify(contacts).saveSale(s.saleId(), customer, "S-1");
        ArgumentCaptor<Draft> d = ArgumentCaptor.forClass(Draft.class);
        verify(queue).enqueue(d.capture());
        assertThat(d.getValue().type()).isEqualTo(NotificationType.RECEIPT);
        assertThat(d.getValue().recipientEmail()).isEqualTo("mary@x.com");
        assertThat(d.getValue().relatedId()).isEqualTo(s.saleId().toString());
    }

    @Test
    void noReceiptForWalkInCustomersOrCustomersWithoutEmail() {
        notifier.saleCompleted(TestData.envelope(EventTypes.SALE_COMPLETED, sale(null), Instant.now()));
        verifyNoInteractions(queue);
        UUID customer = UUID.randomUUID();
        when(contacts.customer(customer)).thenReturn(Optional.of(new CustomerContact(customer, "Mary", null, true)));
        notifier.saleCompleted(TestData.envelope(EventTypes.SALE_COMPLETED, sale(customer), Instant.now()));
        verify(queue, never()).enqueue(any());
    }

    @Test
    void receiptsCanBeSwitchedOff() {
        props.getReceipts().setEnabled(false);
        UUID customer = UUID.randomUUID();
        notifier.saleCompleted(TestData.envelope(EventTypes.SALE_COMPLETED, sale(customer), Instant.now()));
        verify(queue, never()).enqueue(any());
    }

    @Test
    void refundEmailGoesToTheCustomerOfTheSale() {
        UUID saleId = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        UUID returnId = UUID.randomUUID();
        when(contacts.sale(saleId)).thenReturn(Optional.of(new SaleCustomer(saleId, customer, "S-9")));
        when(contacts.customer(customer)).thenReturn(Optional.of(new CustomerContact(customer, "Mary", "mary@x.com", true)));
        notifier.refundCompleted(TestData.envelope(EventTypes.REFUND_COMPLETED,
                new RefundCompleted(saleId, returnId, new BigDecimal("5.00")), Instant.now()));
        ArgumentCaptor<Draft> d = ArgumentCaptor.forClass(Draft.class);
        verify(queue).enqueue(d.capture());
        assertThat(d.getValue().type()).isEqualTo(NotificationType.REFUND);
        assertThat(d.getValue().relatedId()).isEqualTo(returnId.toString());
        assertThat(d.getValue().subject()).contains("S-9");
    }

    @Test
    void customerEventsUpdateTheContactBook() {
        UUID id = UUID.randomUUID();
        notifier.customer(TestData.envelope(EventTypes.CUSTOMER_UPDATED,
                new CustomerSnapshot(id, "C-1", "Mary Lee", "mary@x.com", "555", true), Instant.now()));
        verify(contacts).upsertCustomer(id, "Mary Lee", "mary@x.com", true);
    }
}
