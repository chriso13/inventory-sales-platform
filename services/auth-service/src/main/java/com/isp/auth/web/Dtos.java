package com.isp.auth.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.Set;
import java.util.UUID;

/** Request/response records for auth-service. */
public final class Dtos {
    private Dtos() { }

    /** branchId / allBranches are used by head office users only; branch staff always work in their own branch. */
    public record LoginRequest(@NotBlank String username, @NotBlank String password, UUID branchId, Boolean allBranches) {
        public LoginRequest(String username, String password) { this(username, password, null, null); }
    }
    public record SwitchBranchRequest(@NotBlank String refreshToken, UUID branchId, boolean allBranches) { }
    public record RefreshRequest(@NotBlank String refreshToken) { }
    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) { }

    /** branchId = working branch (null = All branches); homeBranchId = where the user is assigned. */
    public record UserSummary(UUID id, String username, String fullName, String language,
                              Set<String> roles, Set<String> permissions, UUID branchId, UUID homeBranchId,
                              boolean headOffice) { }

    public record TokenResponse(String accessToken, String refreshToken, String tokenType, long expiresIn,
                                boolean mustChangePassword, UserSummary user) { }

    // ---- internal (service-to-service) ----
    public record CreateCredentialRequest(@NotNull UUID userId, @NotBlank String username,
                                          @NotBlank String password, boolean mustChangePassword) { }
    public record PasswordRequest(@NotBlank String password, boolean mustChangePassword) { }
    public record EnabledRequest(boolean enabled) { }
}
