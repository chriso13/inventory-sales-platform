package com.isp.reporting.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.ZoneId;

@Component
@ConfigurationProperties(prefix = "reporting")
@Getter
@Setter
public class ReportingProperties {

    /** Business time zone: decides which calendar day a sale belongs to and when a week/month/year starts. */
    private String timezone = "America/New_York";
    /** Language of scheduled reports (en or fr). People can still ask for another language manually. */
    private String defaultLanguage = "en";
    private Schedule schedule = new Schedule();

    @Getter
    @Setter
    public static class Schedule {
        private boolean enabled = true;
        /** Local hour (0-23) from which a finished period is turned into a report. */
        private int hour = 6;
        /** Notification retries stop for reports older than this many days. */
        private int retryDays = 7;
    }

    public ZoneId zone() {
        return ZoneId.of(timezone);
    }

    public Clock clock() {
        return Clock.system(zone());
    }
}
