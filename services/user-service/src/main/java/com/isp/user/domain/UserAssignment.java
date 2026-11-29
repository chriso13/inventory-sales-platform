package com.isp.user.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** One period a user worked at a branch. The open one (endedAt null) is the current branch. */
@Entity
@Table(name = "user_assignments")
@Getter
@Setter
@NoArgsConstructor
public class UserAssignment {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID userId;
    private UUID branchId;
    private Instant startedAt = Instant.now();
    private Instant endedAt;
    private String changedBy;
    private String reason;

    public UserAssignment(UUID userId, UUID branchId, String changedBy, String reason) {
        this.userId = userId;
        this.branchId = branchId;
        this.changedBy = changedBy;
        this.reason = reason;
    }
}
