package com.isp.notification.domain;

/** A new email before it is queued. {@code attachments} is a JSON list, or null. */
public record Draft(NotificationType type, String recipientEmail, String recipientName, String language,
                    String subject, String html, String text, String attachments, String relatedId) { }
