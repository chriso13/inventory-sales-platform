package com.isp.user.service;

import com.isp.common.audit.CurrentActor;
import com.isp.common.contract.UserAuthorities;
import com.isp.messaging.audit.AuditClient;
import com.isp.messaging.audit.AuditEvent;
import com.isp.common.web.BusinessException;
import com.isp.common.web.PasswordPolicy;
import com.isp.user.domain.Permission;
import com.isp.user.domain.Role;
import com.isp.user.domain.User;
import com.isp.user.domain.UserAssignment;
import com.isp.user.repo.UserAssignmentRepository;
import com.isp.common.contract.BootstrapIds;
import com.isp.user.repo.RoleRepository;
import com.isp.user.repo.UserRepository;
import com.isp.user.web.Dtos.CreateUserRequest;
import com.isp.user.web.Dtos.UpdateUserRequest;
import com.isp.user.web.Dtos.AssignmentDto;
import com.isp.user.web.Dtos.UserDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class UserService {

    private final UserRepository users;
    private final RoleRepository roles;
    private final AuthClient authClient;
    private final BranchClient branches;
    private final UserAssignmentRepository assignments;
    private final AuditClient audit;

    public UserService(UserRepository users, RoleRepository roles, AuthClient authClient, BranchClient branches,
                       UserAssignmentRepository assignments, AuditClient audit) {
        this.users = users;
        this.roles = roles;
        this.authClient = authClient;
        this.branches = branches;
        this.assignments = assignments;
        this.audit = audit;
    }

    /** User management is security relevant, so these lines are SECURITY level. */
    private void audit(String action, User u, String summary, Map<String, Object> before, Map<String, Object> after,
                       String reason) {
        CurrentActor a = CurrentActor.get();
        audit.record(AuditEvent.builder("USER", action)
                .entity("USER", u.getId(), u.getUsername())
                .actor(a.userId(), a.name())
                .branch(u.getBranchId())
                .ip(a.ip())
                .correlation(a.correlationId())
                .sensitivity(AuditEvent.SECURITY)
                .summary(summary)
                .reason(reason)
                .before(before)
                .after(after)
                .build());
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static Set<String> roleNames(User u) {
        return u.getRoles().stream().map(Role::getName).collect(Collectors.toCollection(TreeSet::new));
    }

    @Transactional(readOnly = true)
    public Page<UserDto> list(String query, Pageable pageable) {
        Page<User> page = (query == null || query.isBlank())
                ? users.findAll(pageable)
                : users.search("%" + query.trim().toLowerCase(Locale.ROOT) + "%", pageable);
        return page.map(UserDto::from);
    }

    @Transactional(readOnly = true)
    public UserDto get(UUID id) {
        return UserDto.from(find(id));
    }

    /**
     * Creates the profile, then the credential in auth-service within the same DB transaction:
     * if auth-service fails the profile insert rolls back. (Credential creation is idempotent, so a retry is safe.)
     */
    @Transactional
    public UserDto create(CreateUserRequest r) {
        String username = r.username().trim().toLowerCase(Locale.ROOT);
        String email = r.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByUsername(username)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.username");
        }
        if (users.existsByEmail(email)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.email");
        }
        PasswordPolicy.validate(r.password());

        User u = new User();
        u.setId(UUID.randomUUID());
        u.setUsername(username);
        u.setEmail(email);
        u.setFullName(r.fullName().trim());
        u.setPhone(r.phone());
        u.setLanguage(r.language() == null ? "en" : r.language());
        u.setRoles(resolveRoles(r.roles()));
        // a user always works at a branch; a single-shop business simply uses the Main Branch
        UUID branchId = r.branchId() != null ? r.branchId() : BootstrapIds.MAIN_BRANCH_ID;
        branches.requireActive(branchId);
        u.setBranchId(branchId);
        users.saveAndFlush(u);
        assignments.save(new UserAssignment(u.getId(), branchId, "system", "Created"));

        authClient.createCredential(u.getId(), username, r.password(), true);
        audit("CREATE", u, "User " + username + " created",
                null, map("fullName", u.getFullName(), "email", email, "branchId", String.valueOf(branchId),
                        "roles", roleNames(u)), null);
        return UserDto.from(u);
    }

    @Transactional
    public UserDto update(UUID id, UpdateUserRequest r) {
        User u = find(id);
        String email = r.email().trim().toLowerCase(Locale.ROOT);
        if (!email.equals(u.getEmail()) && users.existsByEmail(email)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.email");
        }
        Map<String, Object> before = map("fullName", u.getFullName(), "email", u.getEmail(), "phone", u.getPhone(),
                "language", u.getLanguage());
        u.setEmail(email);
        u.setFullName(r.fullName().trim());
        u.setPhone(r.phone());
        if (r.language() != null) {
            u.setLanguage(r.language());
        }
        Map<String, Object> after = map("fullName", u.getFullName(), "email", u.getEmail(), "phone", u.getPhone(),
                "language", u.getLanguage());
        if (!before.equals(after)) {
            audit("UPDATE", u, "User " + u.getUsername() + " updated", before, after, null);
        }
        return UserDto.from(u);
    }

    /**
     * Moves a user to another branch. The old assignment is closed, so history keeps both periods; past
     * transactions stay with the branch they were made in. The change reaches the user's token at the next refresh.
     */
    @Transactional
    public UserDto transfer(UUID id, UUID branchId, String reason, String actor) {
        User u = find(id);
        if (branchId.equals(u.getBranchId())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.same_branch");
        }
        branches.requireActive(branchId);
        UUID oldBranch = u.getBranchId();
        assignments.findByUserIdAndEndedAtIsNull(id).ifPresent(a -> a.setEndedAt(java.time.Instant.now()));
        assignments.flush();
        assignments.save(new UserAssignment(id, branchId, actor, reason));
        u.setBranchId(branchId);
        audit("TRANSFER", u, "User " + u.getUsername() + " moved to another branch",
                map("branchId", String.valueOf(oldBranch)), map("branchId", String.valueOf(branchId)), reason);
        return UserDto.from(u);
    }

    @Transactional(readOnly = true)
    public List<AssignmentDto> assignmentsOf(UUID id) {
        find(id);
        return assignments.findByUserIdOrderByStartedAtDesc(id).stream().map(AssignmentDto::from).toList();
    }

    @Transactional
    public UserDto setLanguage(UUID id, String language) {
        User u = find(id);
        u.setLanguage(language);
        return UserDto.from(u);
    }

    @Transactional
    public UserDto setActive(UUID id, boolean active, UUID actingUserId) {
        User u = find(id);
        if (!active) {
            if (id.equals(actingUserId)) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.cannot_deactivate_self");
            }
            ensureNotLastSuperAdmin(u);
        }
        u.setActive(active);
        users.saveAndFlush(u);
        authClient.setEnabled(id, active);     // revokes refresh tokens when disabling
        audit(active ? "ACTIVATE" : "DEACTIVATE", u,
                "User " + u.getUsername() + (active ? " activated" : " deactivated"),
                map("active", !active), map("active", active), null);
        return UserDto.from(u);
    }

    @Transactional
    public UserDto assignRoles(UUID id, Set<String> roleNames) {
        User u = find(id);
        Set<Role> newRoles = resolveRoles(roleNames);
        boolean losesSuperAdmin = newRoles.stream().noneMatch(r -> Role.SUPER_ADMIN.equals(r.getName()));
        if (losesSuperAdmin) {
            ensureNotLastSuperAdmin(u);
        }
        Set<String> oldRoles = roleNames(u);
        u.getRoles().clear();
        u.getRoles().addAll(newRoles);
        Set<String> nowRoles = roleNames(u);
        if (!oldRoles.equals(nowRoles)) {
            audit("ROLES_CHANGED", u, "Roles of " + u.getUsername() + " changed",
                    map("roles", oldRoles), map("roles", nowRoles), null);
        }
        return UserDto.from(u);
    }

    @Transactional
    public void resetPassword(UUID id, String newPassword) {
        User u = find(id);
        PasswordPolicy.validate(newPassword);
        authClient.resetPassword(id, newPassword, true);
        audit("PASSWORD_RESET", u, "Password of " + u.getUsername() + " reset by an administrator", null, null, null);
    }

    /** Roles and permissions for JWT claims (called by auth-service at login and refresh). */
    @Transactional(readOnly = true)
    public UserAuthorities authorities(UUID id) {
        User u = users.findWithAuthorities(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
        Set<String> roleNames = u.getRoles().stream().map(Role::getName).collect(Collectors.toCollection(TreeSet::new));
        Set<String> permissions = u.getRoles().stream()
                .flatMap(r -> r.getPermissions().stream())
                .map(Permission::getCode)
                .collect(Collectors.toCollection(TreeSet::new));
        return new UserAuthorities(u.getId(), u.getUsername(), u.getFullName(), u.getLanguage(), u.isActive(),
                roleNames, permissions, u.getBranchId());
    }

    private User find(UUID id) {
        return users.findById(id).orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
    }

    private Set<Role> resolveRoles(Collection<String> names) {
        if (names == null || names.isEmpty()) {
            return new HashSet<>();
        }
        Set<String> wanted = names.stream().map(n -> n.trim().toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
        List<Role> found = roles.findByNameIn(wanted);
        if (found.size() != wanted.size()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.role_not_found");
        }
        return new HashSet<>(found);
    }

    private void ensureNotLastSuperAdmin(User u) {
        boolean isActiveSuperAdmin = u.isActive()
                && u.getRoles().stream().anyMatch(r -> Role.SUPER_ADMIN.equals(r.getName()));
        if (isActiveSuperAdmin && users.countByActiveTrueAndRoles_Name(Role.SUPER_ADMIN) <= 1) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.last_super_admin");
        }
    }
}
