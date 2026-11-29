package com.isp.notification.web;

import com.isp.notification.domain.Notification;
import com.isp.notification.domain.NotificationStatus;
import com.isp.notification.domain.NotificationType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    public record NotificationDto(UUID id, NotificationType type, NotificationStatus status, String recipientEmail,
                                  String recipientName, String language, String subject, String relatedId,
                                  boolean hasAttachments, int attempts, String lastError, Instant createdAt,
                                  Instant nextAttemptAt, Instant sentAt, String bodyHtml) {

        /** The list leaves the body out (it can be large); the detail view includes it. */
        static NotificationDto from(Notification n, boolean withBody) {
            return new NotificationDto(n.id(), n.type(), n.status(), n.recipientEmail(), n.recipientName(),
                    n.language(), n.subject(), n.relatedId(), n.attachments() != null, n.attempts(), n.lastError(),
                    n.createdAt(), n.nextAttemptAt(), n.sentAt(), withBody ? n.bodyHtml() : null);
        }
    }

    public record TestEmailRequest(@NotBlank @Email @Size(max = 160) String email,
                                   @Pattern(regexp = "en|fr", message = "must be en or fr") String language) { }
}
