package com.isp.notification.service;

import com.isp.notification.config.NotificationProperties;
import com.isp.notification.domain.Notification;
import com.isp.notification.domain.NotificationStatus;
import com.isp.notification.domain.NotificationType;
import com.isp.notification.repo.NotificationQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

class NotificationSenderTest {

    static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");

    NotificationQueue queue = mock(NotificationQueue.class);
    MailGateway gateway = mock(MailGateway.class);
    AttachmentFetcher fetcher = mock(AttachmentFetcher.class);
    NotificationProperties props = new NotificationProperties();   // max 5 attempts
    NotificationSender sender;

    @BeforeEach
    void setUp() {
        sender = new NotificationSender(queue, gateway, fetcher, props, Clock.fixed(NOW, ZoneOffset.UTC));
        when(fetcher.fetch(any())).thenReturn(List.of());
    }

    private Notification mail(int attempts) {
        return new Notification(UUID.randomUUID(), NotificationType.REPORT, "a@x.com", "Ann", "en", "Subject", "<p>x</p>",
                "x", null, "rel", NotificationStatus.SENDING, attempts, null, NOW, NOW, null);
    }

    @Test
    void successMarksTheEmailSent() {
        Notification n = mail(1);
        sender.sendOne(n);
        verify(gateway).send(any());
        verify(queue).markSent(n.id());
    }

    @Test
    void firstFailureGoesBackToTheQueueInOneMinute() {
        Notification n = mail(1);
        doThrow(new IllegalStateException("smtp down")).when(gateway).send(any());
        sender.sendOne(n);
        ArgumentCaptor<Instant> next = ArgumentCaptor.forClass(Instant.class);
        verify(queue).reschedule(org.mockito.ArgumentMatchers.eq(n.id()), next.capture(), anyString());
        assertThat(next.getValue()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
        verify(queue, never()).markFailed(any(), any());
    }

    @Test
    void lastAttemptFailureIsFinal() {
        Notification n = mail(5);
        doThrow(new IllegalStateException("smtp down")).when(gateway).send(any());
        sender.sendOne(n);
        verify(queue).markFailed(org.mockito.ArgumentMatchers.eq(n.id()), anyString());
        verify(queue, never()).reschedule(any(), any(), any());
    }

    @Test
    void anEmailTakenTooManyTimesIsNotSentAgain() {
        Notification n = mail(6);
        sender.sendOne(n);
        verify(gateway, never()).send(any());
        verify(queue).markFailed(org.mockito.ArgumentMatchers.eq(n.id()), anyString());
    }

    @Test
    void attachmentDownloadFailureIsRetried() {
        Notification n = mail(2);
        when(fetcher.fetch(any())).thenThrow(new IllegalStateException("reporting-service down"));
        sender.sendOne(n);
        verify(gateway, never()).send(any());
        verify(queue).reschedule(org.mockito.ArgumentMatchers.eq(n.id()), any(), anyString());
    }

    @Test
    void backoffGrowsAndIsCapped() {
        assertThat(NotificationSender.backoff(1)).isEqualTo(Duration.ofMinutes(1));
        assertThat(NotificationSender.backoff(3)).isEqualTo(Duration.ofMinutes(15));
        assertThat(NotificationSender.backoff(99)).isEqualTo(Duration.ofMinutes(720));
        assertThat(NotificationSender.backoff(0)).isEqualTo(Duration.ofMinutes(1));
    }

    @Test
    void sendDueHandlesTheWholeBatch() {
        when(queue.claim(20, 5)).thenReturn(List.of(mail(1), mail(1)));
        assertThat(sender.sendDue()).isEqualTo(2);
        verify(gateway, org.mockito.Mockito.times(2)).send(any());
    }
}
