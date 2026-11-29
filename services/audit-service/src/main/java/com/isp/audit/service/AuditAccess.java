package com.isp.audit.service;

import com.isp.common.security.BranchScope;
import com.isp.common.security.Permissions;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What the signed-in user may read: which sensitivity levels, and which branch. Both come from the signed token,
 * never from the request.
 */
public record AuditAccess(List<String> levels, UUID branchId, String userId, String userName) {

    public static AuditAccess of(Jwt jwt) {
        List<String> claim = jwt.getClaimAsStringList("permissions");
        Set<String> permissions = claim == null ? Set.of() : new HashSet<>(claim);
        List<String> levels = new ArrayList<>();
        if (permissions.contains(Permissions.AUDIT_VIEW)) {
            levels.add("GENERAL");
            levels.add("INVENTORY");
        }
        if (permissions.contains(Permissions.AUDIT_VIEW_FINANCIAL)) {
            levels.add("FINANCIAL");
        }
        if (permissions.contains(Permissions.AUDIT_VIEW_SECURITY)) {
            levels.add("SECURITY");
        }
        String name = jwt.getClaimAsString("name");
        if (name == null || name.isBlank()) {
            name = jwt.getClaimAsString("username");
        }
        return new AuditAccess(levels, BranchScope.of(jwt).filter(), jwt.getSubject(), name);
    }
}
