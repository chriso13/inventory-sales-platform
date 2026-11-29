package com.isp.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

import java.time.Duration;

/** Bound from config-repo/auth-service.yml (prefix "auth"). */
@ConfigurationProperties(prefix = "auth")
public record AuthProperties(Resource privateKeyLocation,
                             Duration accessTokenTtl,
                             Duration refreshTokenTtl,
                             String issuer,
                             int maxFailedAttempts,
                             Duration lockDuration,
                             String adminPassword) {
}
