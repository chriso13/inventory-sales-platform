package com.isp.notification.service;

import com.isp.messaging.EventEnvelope;
import com.isp.messaging.Events;
import com.isp.notification.config.NotificationProperties;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.time.Instant;
import java.util.UUID;

final class TestData {
    private TestData() { }

    static ResourceBundleMessageSource messages() {
        ResourceBundleMessageSource ms = new ResourceBundleMessageSource();
        ms.setBasename("notification-messages");
        ms.setDefaultEncoding("UTF-8");
        ms.setFallbackToSystemLocale(false);
        return ms;
    }

    static EmailTemplates templates() {
        return new EmailTemplates(messages(), new NotificationProperties());
    }

    static EventEnvelope envelope(String type, Object payload, Instant occurredAt) {
        return new EventEnvelope(UUID.randomUUID(), type, 1, occurredAt, "agg", Events.MAPPER.valueToTree(payload));
    }
}
