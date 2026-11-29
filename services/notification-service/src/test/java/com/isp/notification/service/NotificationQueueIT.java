package com.isp.notification.service;

import com.isp.notification.domain.Draft;
import com.isp.notification.domain.NotificationStatus;
import com.isp.notification.domain.NotificationType;
import com.isp.notification.repo.ContactStore;
import com.isp.notification.repo.NotificationQueue;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The email queue on real PostgreSQL: no duplicates, claiming, retry back to the queue, manual retry. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({NotificationQueue.class, ContactStore.class})
class NotificationQueueIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired NotificationQueue queue;
    @Autowired ContactStore contacts;

    private Draft draft(String email, String related) {
        return new Draft(NotificationType.REPORT, email, "Ann", "en", "Subject", "<p>x</p>", "x", null, related);
    }

    @Test
    void sameEmailAboutTheSameThingIsQueuedOnce() {
        assertThat(queue.enqueue(draft("ann@x.com", "r1"))).isTrue();
        assertThat(queue.enqueue(draft("ANN@x.com", "r1"))).isFalse();       // same address, other case
        assertThat(queue.enqueue(draft("ann@x.com", "r2"))).isTrue();        // other report
        assertThat(queue.enqueue(draft("bob@x.com", "r1"))).isTrue();        // other person
        assertThat(queue.count(null, null)).isEqualTo(3);
    }

    @Test
    void testEmailsWithoutRelatedIdCanRepeat() {
        assertThat(queue.enqueue(new Draft(NotificationType.TEST, "a@x.com", null, "en", "s", "h", "t", null, null))).isTrue();
        assertThat(queue.enqueue(new Draft(NotificationType.TEST, "a@x.com", null, "en", "s", "h", "t", null, null))).isTrue();
    }

    @Test
    void claimTakesDueEmailsOnlyOnce() {
        queue.enqueue(draft("a@x.com", "r1"));
        queue.enqueue(draft("b@x.com", "r1"));
        var first = queue.claim(10, 5);
        assertThat(first).hasSize(2);
        assertThat(first).allSatisfy(n -> {
            assertThat(n.status()).isEqualTo(NotificationStatus.SENDING);
            assertThat(n.attempts()).isEqualTo(1);
        });
        assertThat(queue.claim(10, 5)).isEmpty();   // not due again for 5 minutes
    }

    @Test
    void claimRespectsTheLimit() {
        for (int i = 0; i < 5; i++) {
            queue.enqueue(draft("u" + i + "@x.com", "r"));
        }
        assertThat(queue.claim(3, 5)).hasSize(3);
        assertThat(queue.claim(3, 5)).hasSize(2);
    }

    @Test
    void rescheduledEmailComesBackWhenDueAndFailedCanBeRetried() {
        queue.enqueue(draft("a@x.com", "r1"));
        UUID id = queue.claim(10, 5).get(0).id();
        queue.reschedule(id, Instant.now().minus(1, ChronoUnit.HOURS), "smtp down");
        var again = queue.claim(10, 5);
        assertThat(again).hasSize(1);
        assertThat(again.get(0).attempts()).isEqualTo(2);
        assertThat(again.get(0).lastError()).isEqualTo("smtp down");

        queue.markFailed(id, "gave up");
        assertThat(queue.find(id).orElseThrow().status()).isEqualTo(NotificationStatus.FAILED);
        assertThat(queue.retry(id)).isTrue();
        var retried = queue.find(id).orElseThrow();
        assertThat(retried.status()).isEqualTo(NotificationStatus.PENDING);
        assertThat(retried.attempts()).isZero();
        assertThat(queue.retry(id)).isFalse();      // only FAILED emails can be retried
    }

    @Test
    void sentEmailsLeaveTheQueueAndCountsPerStatusAreComplete() {
        queue.enqueue(draft("a@x.com", "r1"));
        UUID id = queue.claim(10, 5).get(0).id();
        queue.markSent(id);
        assertThat(queue.find(id).orElseThrow().sentAt()).isNotNull();
        var counts = queue.countsByStatus();
        assertThat(counts).containsEntry("SENT", 1L).containsEntry("PENDING", 0L).containsEntry("FAILED", 0L);
        assertThat(queue.list(NotificationStatus.SENT, null, 10, 0)).hasSize(1);
        assertThat(queue.list(NotificationStatus.FAILED, NotificationType.REPORT, 10, 0)).isEmpty();
    }

    @Test
    void contactBookKeepsTheLatestCustomerData() {
        UUID id = UUID.randomUUID();
        contacts.upsertCustomer(id, "Mary", "old@x.com", true);
        contacts.upsertCustomer(id, "Mary Lee", "new@x.com", true);
        assertThat(contacts.customer(id).orElseThrow().email()).isEqualTo("new@x.com");
        UUID sale = UUID.randomUUID();
        contacts.saveSale(sale, id, "S-1");
        contacts.saveSale(sale, id, "S-1");   // duplicate event: no error
        assertThat(contacts.sale(sale).orElseThrow().saleNumber()).isEqualTo("S-1");
    }
}
