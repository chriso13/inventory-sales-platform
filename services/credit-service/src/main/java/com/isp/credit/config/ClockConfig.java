package com.isp.credit.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/** "Today" for due dates and reminders is the business's day, not the server's (UTC in a container). */
@Configuration
public class ClockConfig {

    @Bean
    Clock clock(@Value("${credit.timezone:America/New_York}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }
}
