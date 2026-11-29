package com.isp.audit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The audit trail of the whole platform. It only appends: every service sends its audit lines through Kafka,
 * and this service chains them with hashes so any later change or deletion can be detected.
 */
@SpringBootApplication(scanBasePackages = {"com.isp.audit", "com.isp.common"})
public class AuditServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(AuditServiceApplication.class, args);
    }
}
