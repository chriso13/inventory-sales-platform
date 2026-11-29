package com.isp.reporting.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClockConfig {
    /** One clock in the business time zone; tests replace it with a fixed one. */
    @Bean
    Clock clock(ReportingProperties props) {
        return props.clock();
    }
}
