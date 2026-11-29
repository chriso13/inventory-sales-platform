package com.isp.notification.domain;

import java.time.Instant;
import java.util.UUID;

/** One email (a row of the queue). */
public record Notification(UUID id, NotificationType type, String recipientEmail, String recipientName,
                           String language, String subject, String bodyHtml, String bodyText, String attachments,
                           String relatedId, NotificationStatus status, int attempts, String lastError,
                           Instant createdAt, Instant nextAttemptAt, Instant sentAt) { }
