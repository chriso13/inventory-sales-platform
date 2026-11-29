package com.isp.common.security;

import com.isp.common.web.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/**
 * The branch a request works in. It comes ONLY from the signed token, never from the request body or URL.
 * Branch staff always have a branch. Head office users (permission ALL_BRANCHES) have a working branch,
 * or none = "All branches", which is for reading and reports only.
 */
public record BranchScope(UUID branchId, boolean headOffice) {

    public static BranchScope of(Jwt jwt) {
        String raw = jwt.getClaimAsString("branchId");
        UUID id = raw == null || raw.isBlank() ? null : UUID.fromString(raw);
        return new BranchScope(id, Boolean.TRUE.equals(jwt.getClaimAsBoolean("headOffice")));
    }

    /** True when a head office user looks at the whole business. */
    public boolean allBranches() {
        return branchId == null;
    }

    /** The branch to write to (sales, stock moves, payments...). Refuses in "All branches" mode. */
    public UUID require() {
        if (branchId == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.branch_required");
        }
        return branchId;
    }

    /** The branch to filter reads by; null means no filter (head office, All branches). */
    public UUID filter() {
        return branchId;
    }
}
