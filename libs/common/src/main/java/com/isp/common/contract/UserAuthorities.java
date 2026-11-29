package com.isp.common.contract;

import java.util.Set;
import java.util.UUID;

/**
 * Contract returned by user-service GET /internal/users/{id}/authorities and consumed by auth-service.
 * branchId is the branch the user currently works at (their home branch for head office users).
 */
public record UserAuthorities(UUID userId, String username, String fullName, String language, boolean active,
                              Set<String> roles, Set<String> permissions, UUID branchId) {
}
