package com.isp.notification.service;

import com.isp.notification.config.NotificationProperties;
import com.isp.notification.domain.Notification;
import com.isp.notification.repo.NotificationQueue;
import com.isp.notification.service.MailGateway.Mail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Sends the emails that are due. A failure never loses an email: it goes back to the queue and is tried again
 * after 1, 5, 15, 60 minutes ... until the maximum number of attempts, then it is marked FAILED (and can be
 * retried by hand through the API).
 */
@Service
public class NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(NotificationSender.class);
    static final int[] BACKOFF_MINUTES = {1, 5, 15, 60, 180, 720};

    private final NotificationQueue queue;
    private final MailGateway gateway;
    private final AttachmentFetcher attachments;
    private final NotificationProperties props;
    private final Clock clock;

    public NotificationSender(NotificationQueue queue, MailGateway gateway, AttachmentFetcher attachments,
                              NotificationProperties props, Clock clock) {
        this.queue = queue;
        this.gateway = gateway;
        this.attachments = attachments;
        this.props = props;
        this.clock = clock;
    }

    /** @return how many emails were taken from the queue in this round. */
    public int sendDue() {
        var batch = queue.claim(props.getSender().getBatchSize(), props.getSender().getClaimMinutes());
        for (Notification n : batch) {
            sendOne(n);
        }
        return batch.size();
    }

    void sendOne(Notification n) {
        int max = props.getSender().getMaxAttempts();
        if (n.attempts() > max) {   // taken again and again but never finished: stop
            queue.markFailed(n.id(), "Gave up after " + max + " attempts");
            return;
        }
        try {
            gateway.send(new Mail(n.recipientEmail(), n.recipientName(), n.subject(), n.bodyHtml(), n.bodyText(),
                    attachments.fetch(n.attachments())));
            queue.markSent(n.id());
            log.info("Email {} to {} sent", n.type(), n.recipientEmail());
        } catch (Exception e) {
            String error = e.getClass().getSimpleName() + ": " + e.getMessage();
            if (n.attempts() >= max) {
                queue.markFailed(n.id(), error);
                log.error("Email {} to {} failed for good after {} attempts: {}", n.type(), n.recipientEmail(),
                        n.attempts(), error);
            } else {
                Instant next = Instant.now(clock).plus(backoff(n.attempts()));
                queue.reschedule(n.id(), next, error);
                log.warn("Email {} to {} failed (attempt {}), next try at {}: {}", n.type(), n.recipientEmail(),
                        n.attempts(), next, error);
            }
        }
    }

    static Duration backoff(int attempts) {
        int i = Math.min(Math.max(attempts, 1), BACKOFF_MINUTES.length) - 1;
        return Duration.ofMinutes(BACKOFF_MINUTES[i]);
    }
}
