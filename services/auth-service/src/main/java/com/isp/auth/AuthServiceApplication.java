package com.isp.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Login, JWT issuing, refresh-token rotation and credential storage. */
@SpringBootApplication(scanBasePackages = {"com.isp.auth", "com.isp.common"})
@EnableScheduling
public class AuthServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(AuthServiceApplication.class, args);
    }
}
