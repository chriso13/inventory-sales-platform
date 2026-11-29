package com.isp.notification.service;

import com.isp.notification.config.NotificationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;


@Component
public class NotificationScheduler {

    private static final Logger log = LoggerFactory.getLogger(NotificationScheduler.class);

    private final NotificationSender sender;
    private final NotificationProperties props;

    public NotificationScheduler(NotificationSender sender, NotificationProperties props) {
        this.sender = sender;
        this.props = props;
    }

    @Scheduled(fixedDelayString = "${notification.sender.poll-ms:5000}", initialDelay = 10000)
    public void run() {
        if (!props.getSender().isEnabled()) {
            return;
        }
        try {
            // keep going while the queue is full, but never forever in one round
            for (int round = 0; round < 10; round++) {
                if (sender.sendDue() < props.getSender().getBatchSize()) {
                    break;
                }
            }
        } catch (Exception e) {
            log.error("Email sender round failed", e);
        }
    }
}
