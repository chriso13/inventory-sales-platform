package com.isp.auth.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "credentials")
@Getter
@Setter
@NoArgsConstructor
public class Credential {

    @Id
    private UUID userId;
    private String username;
    private String passwordHash;
    private boolean enabled = true;
    private boolean mustChangePassword;
    private int failedAttempts;
    private Instant lockedUntil;
    private Instant passwordChangedAt = Instant.now();
    private Instant createdAt = Instant.now();

    public Credential(UUID userId, String username, String passwordHash, boolean mustChangePassword) {
        this.userId = userId;
        this.username = username;
        this.passwordHash = passwordHash;
        this.mustChangePassword = mustChangePassword;
    }

    /** Counts a failed login; locks the account for {@code lock} once {@code max} failures are reached. */
    public void registerFailure(int max, Duration lock, Instant now) {
        if (lockedUntil != null && lockedUntil.isBefore(now)) {   // previous lock expired -> start over
            failedAttempts = 0;
            lockedUntil = null;
        }
        failedAttempts++;
        if (failedAttempts >= max) {
            lockedUntil = now.plus(lock);
            failedAttempts = 0;
        }
    }

    public void clearFailures() {
        failedAttempts = 0;
        lockedUntil = null;
    }

    public void changePassword(String newHash, boolean mustChange) {
        this.passwordHash = newHash;
        this.mustChangePassword = mustChange;
        this.passwordChangedAt = Instant.now();
        clearFailures();
    }
}
