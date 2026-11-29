package com.isp.user.web;

import com.isp.user.domain.Permission;
import com.isp.user.domain.Role;
import com.isp.user.domain.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

public final class Dtos {
    private Dtos() { }

    public record UserDto(UUID id, String username, String email, String fullName, String phone, String language,
                          boolean active, UUID branchId, Set<String> roles, Instant createdAt) {
        public static UserDto from(User u) {
            return new UserDto(u.getId(), u.getUsername(), u.getEmail(), u.getFullName(), u.getPhone(),
                    u.getLanguage(), u.isActive(), u.getBranchId(),
                    u.getRoles().stream().map(Role::getName).collect(Collectors.toCollection(TreeSet::new)),
                    u.getCreatedAt());
        }
    }

    public record CreateUserRequest(
            @NotBlank @Size(min = 3, max = 50) @Pattern(regexp = "^[A-Za-z0-9._-]+$") String username,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 120) String fullName,
            @Size(max = 30) String phone,
            @Pattern(regexp = "^(en|fr)$") String language,
            @NotBlank String password,
            Set<String> roles,
            UUID branchId) { }

    public record UpdateUserRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 120) String fullName,
            @Size(max = 30) String phone,
            @Pattern(regexp = "^(en|fr)$") String language) { }

    public record StatusRequest(boolean active) { }
    public record TransferRequest(@NotNull UUID branchId, @Size(max = 300) String reason) { }
    public record AssignmentDto(UUID id, UUID branchId, Instant startedAt, Instant endedAt, String changedBy, String reason) {
        public static AssignmentDto from(com.isp.user.domain.UserAssignment a) {
            return new AssignmentDto(a.getId(), a.getBranchId(), a.getStartedAt(), a.getEndedAt(), a.getChangedBy(), a.getReason());
        }
    }
    public record RolesRequest(@NotNull Set<String> roles) { }
    public record ResetPasswordRequest(@NotBlank String password) { }
    public record LanguageRequest(@NotBlank @Pattern(regexp = "^(en|fr)$") String language) { }

    public record RoleDto(UUID id, String name, String description, boolean systemRole, Set<String> permissions) {
        public static RoleDto from(Role r) {
            return new RoleDto(r.getId(), r.getName(), r.getDescription(), r.isSystemRole(),
                    r.getPermissions().stream().map(Permission::getCode).collect(Collectors.toCollection(TreeSet::new)));
        }
    }

    public record CreateRoleRequest(
            @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{2,49}$") String name,
            @Size(max = 255) String description,
            Set<String> permissions) { }

    public record UpdateRoleRequest(@Size(max = 255) String description) { }
    public record PermissionsRequest(@NotNull Set<String> permissions) { }

    public record PermissionDto(String code, String module, String description) {
        public static PermissionDto from(Permission p) {
            return new PermissionDto(p.getCode(), p.getModule(), p.getDescription());
        }
    }
}
