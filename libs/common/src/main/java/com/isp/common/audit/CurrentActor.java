package com.isp.common.audit;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

/**
 * Who is making the current request, for audit lines. Read from the signed token and the HTTP request,
 * so a service method does not need the caller passed down to it.
 */
public record CurrentActor(String userId, String name, UUID branchId, String ip, String correlationId) {

    public static CurrentActor get() {
        String userId = null;
        String name = null;
        UUID branch = null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            userId = jwt.getSubject();
            name = jwt.getClaimAsString("name");
            if (name == null || name.isBlank()) {
                name = jwt.getClaimAsString("username");
            }
            String raw = jwt.getClaimAsString("branchId");
            if (raw != null && !raw.isBlank()) {
                try {
                    branch = UUID.fromString(raw);
                } catch (IllegalArgumentException ignored) {
                    // not a branch id: leave empty
                }
            }
        }
        String ip = null;
        String correlation = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            var req = attrs.getRequest();
            String forwarded = req.getHeader("X-Forwarded-For");
            ip = forwarded != null && !forwarded.isBlank() ? forwarded.split(",")[0].trim() : req.getRemoteAddr();
            correlation = req.getHeader("X-Correlation-Id");
        }
        return new CurrentActor(userId, name, branch, ip, correlation);
    }

    /** The request address only (used where nobody is signed in yet, e.g. a login attempt). */
    public static String requestIp() {
        return get().ip();
    }
}
