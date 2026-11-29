package com.isp.notification.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.ZoneId;

@Component
@ConfigurationProperties(prefix = "notification")
@Getter
@Setter
public class NotificationProperties {

    /** Language of emails to people whose language is unknown (customers). en or fr. */
    private String defaultLanguage = "en";
    /** Time zone used to print dates in emails. */
    private String timezone = "America/New_York";
    /** Role that receives low-stock alerts. */
    private String lowStockPermission = "INVENTORY_ADJUST";
    /** Events older than this are not turned into emails: a first start replays the whole history from Kafka. */
    private int maxEventAgeHours = 48;
    private Mail mail = new Mail();
    private Sender sender = new Sender();
    private Receipts receipts = new Receipts();
    private Credit credit = new Credit();

    @Getter
    @Setter
    public static class Mail {
        private String from = "no-reply@inventory-sales.local";
        private String fromName = "Chrisoflow";
    }

    @Getter
    @Setter
    public static class Sender {
        private boolean enabled = true;
        private int batchSize = 20;
        /** After this many failed attempts the email is marked FAILED (it can be retried by hand). */
        private int maxAttempts = 5;
        /** A claimed email that was not finished within this time is picked up again (service crashed). */
        private int claimMinutes = 5;
    }

    @Getter
    @Setter
    public static class Receipts {
        private boolean enabled = true;
        private boolean refunds = true;
    }

    @Getter
    @Setter
    public static class Credit {
        /** Emails about credit purchases, repayments, limit alerts, suspensions and payment reminders. */
        private boolean enabled = true;
        /** People who receive the alerts about a customer's account (limit reached, suspension, failed payment). */
        private String managerPermission = "CREDIT_MANAGE";
    }

    public ZoneId zone() {
        return ZoneId.of(timezone);
    }
}
