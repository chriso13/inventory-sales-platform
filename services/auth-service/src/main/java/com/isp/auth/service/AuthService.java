package com.isp.auth.service;

import com.isp.auth.config.AuthProperties;
import com.isp.auth.domain.Credential;
import com.isp.auth.domain.RefreshToken;
import com.isp.auth.repo.CredentialRepository;
import com.isp.auth.repo.RefreshTokenRepository;
import com.isp.auth.web.Dtos.ChangePasswordRequest;
import com.isp.auth.web.Dtos.LoginRequest;
import com.isp.auth.web.Dtos.TokenResponse;
import com.isp.auth.web.Dtos.UserSummary;
import com.isp.common.audit.CurrentActor;
import com.isp.common.contract.UserAuthorities;
import com.isp.common.security.Permissions;
import com.isp.common.web.BusinessException;
import com.isp.common.web.PasswordPolicy;
import com.isp.messaging.audit.AuditClient;
import com.isp.messaging.audit.AuditEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Login, refresh-token rotation (with reuse detection), logout and password change.
 * noRollbackFor keeps failure counters and family revocations even though a BusinessException is thrown.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final CredentialRepository credentials;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;
    private final JwtService jwtService;
    private final UserDirectoryClient directory;
    private final BranchDirectoryClient branchDirectory;
    private final AuthProperties props;
    private final AuditClient audit;
    private final String dummyHash;

    public AuthService(CredentialRepository credentials, RefreshTokenRepository refreshTokens,
                       PasswordEncoder encoder, JwtService jwtService, UserDirectoryClient directory,
                       BranchDirectoryClient branchDirectory, AuthProperties props, AuditClient audit) {
        this.credentials = credentials;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.jwtService = jwtService;
        this.directory = directory;
        this.branchDirectory = branchDirectory;
        this.props = props;
        this.audit = audit;
        this.dummyHash = encoder.encode("not-a-real-password-1"); // equalizes timing for unknown usernames
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public TokenResponse login(LoginRequest request, String userAgent) {
        String username = request.username().trim().toLowerCase(Locale.ROOT);
        Credential credential = credentials.findByUsername(username).orElse(null);
        if (credential == null) {
            encoder.matches(request.password(), dummyHash);
            auditSignIn("LOGIN_FAILED", AuditEvent.FAILURE, null, username, "Unknown user name", null);
            throw invalidCredentials();
        }
        Instant now = Instant.now();
        if (credential.getLockedUntil() != null && credential.getLockedUntil().isAfter(now)) {
            auditSignIn("LOGIN_DENIED", AuditEvent.DENIED, credential.getUserId(), username, "Account is locked", null);
            throw new BusinessException(HttpStatus.LOCKED, "error.account_locked");
        }
        if (!encoder.matches(request.password(), credential.getPasswordHash())) {
            credential.registerFailure(props.maxFailedAttempts(), props.lockDuration(), now);
            log.warn("Failed login for user {}", username);
            auditSignIn("LOGIN_FAILED", AuditEvent.FAILURE, credential.getUserId(), username, "Wrong password", null);
            if (credential.getLockedUntil() != null && credential.getLockedUntil().isAfter(now)) {
                auditSignIn("ACCOUNT_LOCKED", AuditEvent.SUCCESS, credential.getUserId(), username,
                        "Locked after repeated wrong passwords", null);
            }
            throw invalidCredentials();
        }
        if (!credential.isEnabled()) {
            auditSignIn("LOGIN_DENIED", AuditEvent.DENIED, credential.getUserId(), username, "Account is disabled", null);
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.account_disabled");
        }
        credential.clearFailures();
        UserAuthorities authorities = directory.authorities(credential.getUserId());
        if (!authorities.active()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.account_disabled");
        }
        UUID working = loginBranch(authorities, request.branchId(), Boolean.TRUE.equals(request.allBranches()));
        auditSignIn("LOGIN", AuditEvent.SUCCESS, credential.getUserId(), username, null, working);
        return issue(credential, authorities, UUID.randomUUID(), userAgent, working);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public TokenResponse refresh(String rawToken, String userAgent) {
        RefreshToken token = refreshTokens.findByTokenHash(TokenUtil.sha256(rawToken))
                .orElseThrow(AuthService::invalidToken);
        if (token.isRevoked()) {
            // A rotated token was presented again: assume theft and kill the whole session family.
            refreshTokens.revokeFamily(token.getFamilyId());
            log.warn("Refresh token reuse detected for user {}", token.getUserId());
            auditSignIn("TOKEN_REUSE_DETECTED", AuditEvent.DENIED, token.getUserId(), usernameOf(token.getUserId()),
                    "A used refresh token was presented again; every session of this sign-in was closed", null);
            throw invalidToken();
        }
        if (token.getExpiresAt().isBefore(Instant.now())) {
            throw invalidToken();
        }
        Credential credential = credentials.findById(token.getUserId()).orElseThrow(AuthService::invalidToken);
        if (!credential.isEnabled()) {
            throw invalidToken();
        }
        UserAuthorities authorities = directory.authorities(credential.getUserId()); // picks up permission changes
        if (!authorities.active()) {
            throw invalidToken();
        }
        token.setRevoked(true);
        // branch staff always follow their current assignment (so a transfer applies at the next refresh);
        // head office keeps the working branch they chose
        UUID working = isHeadOffice(authorities) ? token.getWorkingBranchId() : staffBranch(authorities);
        return issue(credential, authorities, token.getFamilyId(), userAgent, working);
    }

    /** Head office: change the working branch (or All branches) without signing in again. */
    @Transactional(noRollbackFor = BusinessException.class)
    public TokenResponse switchBranch(String rawToken, UUID branchId, boolean allBranches, String userAgent) {
        RefreshToken token = refreshTokens.findByTokenHash(TokenUtil.sha256(rawToken))
                .orElseThrow(AuthService::invalidToken);
        if (token.isRevoked() || token.getExpiresAt().isBefore(Instant.now())) {
            throw invalidToken();
        }
        Credential credential = credentials.findById(token.getUserId()).orElseThrow(AuthService::invalidToken);
        if (!credential.isEnabled()) {
            throw invalidToken();
        }
        UserAuthorities authorities = directory.authorities(credential.getUserId());
        if (!authorities.active()) {
            throw invalidToken();
        }
        if (!isHeadOffice(authorities)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.branch_not_allowed");
        }
        UUID working = allBranches ? null : branchId;
        if (!allBranches && branchId == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.branch_required");
        }
        if (working != null) {
            branchDirectory.requireActive(working);
        }
        token.setRevoked(true);
        auditSignIn("BRANCH_SWITCHED", AuditEvent.SUCCESS, credential.getUserId(), credential.getUsername(),
                allBranches ? "Working on all branches" : null, working);
        return issue(credential, authorities, token.getFamilyId(), userAgent, working);
    }

    private static boolean isHeadOffice(UserAuthorities a) {
        return a.permissions().contains(Permissions.ALL_BRANCHES);
    }

    private static UUID staffBranch(UserAuthorities a) {
        if (a.branchId() == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.no_branch");
        }
        return a.branchId();
    }

    /** Branch staff: their own branch. Head office: the requested branch, All branches, or their home branch. */
    private UUID loginBranch(UserAuthorities a, UUID requested, boolean allBranches) {
        if (!isHeadOffice(a)) {
            if (requested != null && !requested.equals(a.branchId())) {
                throw new BusinessException(HttpStatus.FORBIDDEN, "error.branch_not_allowed");
            }
            return staffBranch(a);
        }
        if (allBranches) {
            return null;
        }
        UUID working = requested != null ? requested : a.branchId();
        if (working != null && requested != null) {
            branchDirectory.requireActive(working);
        }
        return working;
    }

    @Transactional
    public void logout(String rawToken) {
        refreshTokens.findByTokenHash(TokenUtil.sha256(rawToken)).ifPresent(t -> {
            refreshTokens.revokeFamily(t.getFamilyId());
            auditSignIn("LOGOUT", AuditEvent.SUCCESS, t.getUserId(), usernameOf(t.getUserId()), null, null);
        });
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        Credential credential = credentials.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
        if (!encoder.matches(request.currentPassword(), credential.getPasswordHash())) {
            auditSignIn("PASSWORD_CHANGE_FAILED", AuditEvent.FAILURE, userId, credential.getUsername(),
                    "Current password was wrong", null);
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.password_incorrect");
        }
        PasswordPolicy.validate(request.newPassword());
        if (request.newPassword().equals(request.currentPassword())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.password_reuse");
        }
        credential.changePassword(encoder.encode(request.newPassword()), false);
        refreshTokens.revokeAllForUser(userId);   // force re-login on all devices
        auditSignIn("PASSWORD_CHANGED", AuditEvent.SUCCESS, userId, credential.getUsername(),
                "All sessions were closed", null);
    }

    private String usernameOf(UUID userId) {
        return credentials.findById(userId).map(Credential::getUsername).orElse(null);
    }

    /**
     * Sign-in and password lines belong to the SECURITY level. They join this transaction; login keeps its
     * failures because that method does not roll back on a BusinessException.
     */
    private void auditSignIn(String action, String outcome, UUID userId, String username, String reason, UUID branch) {
        audit.recordAnywhere(AuditEvent.builder("AUTH", action)
                .entity("USER", userId, username)
                .actor(userId == null ? null : userId.toString(), username)
                .branch(branch)
                .ip(CurrentActor.requestIp())
                .outcome(outcome)
                .sensitivity(AuditEvent.SECURITY)
                .reason(reason)
                .summary(summary(action, username))
                .build());
    }

    private static String summary(String action, String username) {
        String who = username == null ? "unknown user" : username;
        return switch (action) {
            case "LOGIN" -> who + " signed in";
            case "LOGIN_FAILED" -> "Failed sign-in for " + who;
            case "LOGIN_DENIED" -> "Sign-in refused for " + who;
            case "ACCOUNT_LOCKED" -> who + " was locked out";
            case "LOGOUT" -> who + " signed out";
            case "PASSWORD_CHANGED" -> who + " changed their password";
            case "PASSWORD_CHANGE_FAILED" -> who + " failed to change their password";
            case "TOKEN_REUSE_DETECTED" -> "Possible stolen session for " + who;
            case "BRANCH_SWITCHED" -> who + " switched working branch";
            default -> action + " " + who;
        };
    }

    private TokenResponse issue(Credential credential, UserAuthorities authorities, UUID familyId, String userAgent,
                                UUID workingBranch) {
        String access = jwtService.createAccessToken(authorities, workingBranch);
        String rawRefresh = TokenUtil.newOpaqueToken();
        String agent = userAgent == null ? null : userAgent.substring(0, Math.min(userAgent.length(), 255));
        refreshTokens.save(new RefreshToken(credential.getUserId(), familyId, TokenUtil.sha256(rawRefresh),
                Instant.now().plus(props.refreshTokenTtl()), agent, workingBranch));
        UserSummary summary = new UserSummary(authorities.userId(), authorities.username(), authorities.fullName(),
                authorities.language(), authorities.roles(), authorities.permissions(), workingBranch, authorities.branchId(),
                isHeadOffice(authorities));
        return new TokenResponse(access, rawRefresh, "Bearer", props.accessTokenTtl().toSeconds(),
                credential.isMustChangePassword(), summary);
    }

    private static BusinessException invalidCredentials() {
        return new BusinessException(HttpStatus.UNAUTHORIZED, "error.invalid_credentials");
    }

    private static BusinessException invalidToken() {
        return new BusinessException(HttpStatus.UNAUTHORIZED, "error.token_invalid");
    }
}
