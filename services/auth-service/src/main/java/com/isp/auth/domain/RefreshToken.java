package com.isp.auth.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Only the SHA-256 hash of the opaque refresh token is stored. */
@Entity
@Table(name = "refresh_tokens")
@Getter
@Setter
@NoArgsConstructor
public class RefreshToken {

    @Id
    private UUID id = UUID.randomUUID();
    private UUID userId;
    private UUID familyId;
    private String tokenHash;
    private Instant expiresAt;
    private boolean revoked;
    private Instant createdAt = Instant.now();
    private String userAgent;
    /** Head office only: the branch the session works in; null means All branches. */
    private UUID workingBranchId;

    public RefreshToken(UUID userId, UUID familyId, String tokenHash, Instant expiresAt, String userAgent,
                        UUID workingBranchId) {
        this(userId, familyId, tokenHash, expiresAt, userAgent);
        this.workingBranchId = workingBranchId;
    }

    public RefreshToken(UUID userId, UUID familyId, String tokenHash, Instant expiresAt, String userAgent) {
        this.userId = userId;
        this.familyId = familyId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.userAgent = userAgent;
    }
}
