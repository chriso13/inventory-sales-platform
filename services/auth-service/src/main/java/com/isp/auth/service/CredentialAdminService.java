package com.isp.auth.service;

import com.isp.auth.domain.Credential;
import com.isp.auth.repo.CredentialRepository;
import com.isp.auth.repo.RefreshTokenRepository;
import com.isp.auth.web.Dtos.CreateCredentialRequest;
import com.isp.common.web.BusinessException;
import com.isp.common.web.PasswordPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/** Used by user-service (via /internal/credentials) when accounts are created, reset or (de)activated. */
@Service
public class CredentialAdminService {

    private final CredentialRepository credentials;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;

    public CredentialAdminService(CredentialRepository credentials, RefreshTokenRepository refreshTokens,
                                  PasswordEncoder encoder) {
        this.credentials = credentials;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
    }

    /** Idempotent: calling twice for the same userId is a no-op. */
    @Transactional
    public void create(CreateCredentialRequest r) {
        if (credentials.existsById(r.userId())) {
            return;
        }
        String username = r.username().trim().toLowerCase(Locale.ROOT);
        if (credentials.existsByUsername(username)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.username");
        }
        PasswordPolicy.validate(r.password());
        credentials.save(new Credential(r.userId(), username, encoder.encode(r.password()), r.mustChangePassword()));
    }

    @Transactional
    public void resetPassword(UUID userId, String newPassword, boolean mustChange) {
        PasswordPolicy.validate(newPassword);
        Credential c = find(userId);
        c.changePassword(encoder.encode(newPassword), mustChange);
        refreshTokens.revokeAllForUser(userId);
    }

    @Transactional
    public void setEnabled(UUID userId, boolean enabled) {
        Credential c = find(userId);
        c.setEnabled(enabled);
        if (!enabled) {
            refreshTokens.revokeAllForUser(userId);   // existing access tokens expire within minutes
        }
    }

    /** Housekeeping: remove expired refresh tokens daily at 03:15. */
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 15 3 * * *")
    @Transactional
    public void purgeExpiredTokens() {
        refreshTokens.deleteExpired(Instant.now());
    }

    private Credential find(UUID userId) {
        return credentials.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
    }
}
