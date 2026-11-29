package com.isp.user.service;

import com.isp.common.audit.CurrentActor;
import com.isp.common.web.BusinessException;
import com.isp.messaging.audit.AuditClient;
import com.isp.messaging.audit.AuditEvent;
import com.isp.user.domain.Permission;
import com.isp.user.domain.Role;
import com.isp.user.repo.PermissionRepository;
import com.isp.user.repo.RoleRepository;
import com.isp.user.repo.UserRepository;
import com.isp.user.web.Dtos.CreateRoleRequest;
import com.isp.user.web.Dtos.PermissionDto;
import com.isp.user.web.Dtos.RoleDto;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.Set;
import java.util.UUID;

@Service
public class RoleService {

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final UserRepository users;
    private final AuditClient audit;

    public RoleService(RoleRepository roles, PermissionRepository permissions, UserRepository users,
                       AuditClient audit) {
        this.roles = roles;
        this.permissions = permissions;
        this.users = users;
        this.audit = audit;
    }

    private void audit(String action, Role role, String summary, Map<String, Object> before, Map<String, Object> after) {
        CurrentActor a = CurrentActor.get();
        audit.record(AuditEvent.builder("ROLE", action)
                .entity("ROLE", role.getId(), role.getName())
                .actor(a.userId(), a.name())
                .branch(a.branchId())
                .ip(a.ip())
                .correlation(a.correlationId())
                .sensitivity(AuditEvent.SECURITY)
                .summary(summary)
                .before(before)
                .after(after)
                .build());
    }

    private static Set<String> codes(Role role) {
        return role.getPermissions().stream().map(Permission::getCode).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Map<String, Object> perms(Set<String> codes) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("permissions", codes);
        return m;
    }

    @Transactional(readOnly = true)
    public List<RoleDto> list() {
        return roles.findAll(Sort.by("name")).stream().map(RoleDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<PermissionDto> listPermissions() {
        return permissions.findAll(Sort.by("module", "code")).stream().map(PermissionDto::from).toList();
    }

    @Transactional
    public RoleDto create(CreateRoleRequest r) {
        if (roles.existsByName(r.name())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.role");
        }
        Role role = new Role();
        role.setName(r.name());
        role.setDescription(r.description());
        role.setPermissions(resolve(r.permissions()));
        Role saved = roles.save(role);
        audit("CREATE", saved, "Role " + saved.getName() + " created", null, perms(codes(saved)));
        return RoleDto.from(saved);
    }

    @Transactional
    public RoleDto updateDescription(UUID id, String description) {
        Role role = find(id);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("description", role.getDescription());
        role.setDescription(description);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("description", description);
        audit("UPDATE", role, "Role " + role.getName() + " description changed", before, after);
        return RoleDto.from(role);
    }

    /** SUPER_ADMIN is immutable so the platform can never be locked out; other system roles are customizable. */
    @Transactional
    public RoleDto setPermissions(UUID id, Set<String> codes) {
        Role role = find(id);
        if (Role.SUPER_ADMIN.equals(role.getName())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.role_system");
        }
        Set<String> before = codes(role);
        role.setPermissions(resolve(codes));
        Set<String> after = codes(role);
        if (!before.equals(after)) {
            audit("PERMISSIONS_CHANGED", role, "Permissions of role " + role.getName() + " changed",
                    perms(before), perms(after));
        }
        return RoleDto.from(role);
    }

    @Transactional
    public void delete(UUID id) {
        Role role = find(id);
        if (role.isSystemRole()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.role_system");
        }
        if (users.existsByRoles_Id(id)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.role_in_use");
        }
        audit("DELETE", role, "Role " + role.getName() + " deleted", perms(codes(role)), null);
        roles.delete(role);
    }

    private Role find(UUID id) {
        return roles.findById(id).orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
    }

    private Set<Permission> resolve(Collection<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return new HashSet<>();
        }
        Set<String> wanted = new HashSet<>(codes);
        List<Permission> found = permissions.findByCodeIn(wanted);
        if (found.size() != wanted.size()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.permission_not_found");
        }
        return new HashSet<>(found);
    }
}
