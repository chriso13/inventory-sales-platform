package com.isp.auth;

import com.isp.auth.config.AuthProperties;
import com.isp.auth.domain.Credential;
import com.isp.auth.domain.RefreshToken;
import com.isp.auth.repo.CredentialRepository;
import com.isp.auth.repo.RefreshTokenRepository;
import com.isp.auth.service.AuthService;
import com.isp.auth.service.JwtService;
import com.isp.auth.service.BranchDirectoryClient;
import com.isp.auth.service.UserDirectoryClient;
import com.isp.auth.web.Dtos.LoginRequest;
import com.isp.auth.web.Dtos.TokenResponse;
import com.isp.common.contract.UserAuthorities;
import com.isp.common.web.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock CredentialRepository credentials;
    @Mock RefreshTokenRepository refreshTokens;
    @Mock JwtService jwtService;
    @Mock UserDirectoryClient directory;
    @Mock BranchDirectoryClient branchDirectory;
    @Mock com.isp.messaging.audit.AuditClient audit;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final AuthProperties props =
            new AuthProperties(null, Duration.ofMinutes(15), Duration.ofDays(7), "test", 3, Duration.ofMinutes(15), "x");

    private AuthService service;
    private UUID userId;
    private Credential credential;

    @BeforeEach
    void setUp() {
        service = new AuthService(credentials, refreshTokens, encoder, jwtService, directory, branchDirectory, props, audit);
        userId = UUID.randomUUID();
        credential = new Credential(userId, "alice", encoder.encode("Passw0rd-ok-1"), false);
    }

    private static final UUID BRANCH = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    private UserAuthorities authorities(boolean active) {
        return new UserAuthorities(userId, "alice", "Alice A", "en", active, Set.of("CASHIER"), Set.of("SALE_CREATE"), BRANCH);
    }

    @Test
    void loginSucceedsAndStoresHashedRefreshToken() {
        when(credentials.findByUsername("alice")).thenReturn(Optional.of(credential));
        when(directory.authorities(userId)).thenReturn(authorities(true));
        when(jwtService.createAccessToken(any(), any())).thenReturn("jwt-token");

        TokenResponse response = service.login(new LoginRequest("Alice", "Passw0rd-ok-1"), "JUnit");

        assertThat(response.accessToken()).isEqualTo("jwt-token");
        assertThat(response.refreshToken()).isNotBlank();
        verify(refreshTokens).save(any(RefreshToken.class));
    }

    @Test
    void wrongPasswordIsRejectedAndCounted() {
        when(credentials.findByUsername("alice")).thenReturn(Optional.of(credential));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.login(new LoginRequest("alice", "wrong-password-1"), null));

        assertThat(ex.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(credential.getFailedAttempts()).isEqualTo(1);
    }

    @Test
    void accountLocksAfterMaxFailures() {
        when(credentials.findByUsername("alice")).thenReturn(Optional.of(credential));
        for (int i = 0; i < 3; i++) {
            assertThrows(BusinessException.class,
                    () -> service.login(new LoginRequest("alice", "wrong-password-1"), null));
        }
        assertThat(credential.getLockedUntil()).isAfter(Instant.now());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.login(new LoginRequest("alice", "Passw0rd-ok-1"), null));
        assertThat(ex.getStatus()).isEqualTo(HttpStatus.LOCKED);
    }

    @Test
    void reusedRefreshTokenRevokesWholeFamily() {
        UUID family = UUID.randomUUID();
        RefreshToken used = new RefreshToken(userId, family, "hash", Instant.now().plusSeconds(600), null);
        used.setRevoked(true);
        when(refreshTokens.findByTokenHash(any())).thenReturn(Optional.of(used));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.refresh("stolen-token", null));

        assertThat(ex.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(refreshTokens).revokeFamily(family);
    }

    @Test
    void branchStaffCannotWorkInAnotherBranch() {
        when(credentials.findByUsername("alice")).thenReturn(Optional.of(credential));
        when(directory.authorities(userId)).thenReturn(authorities(true));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.login(new LoginRequest("alice", "Passw0rd-ok-1", UUID.randomUUID(), null), "JUnit"));

        assertThat(ex.getCode()).isEqualTo("error.branch_not_allowed");
    }

    @Test
    void headOfficeCanSignInToAllBranchesWithNoWorkingBranch() {
        when(credentials.findByUsername("alice")).thenReturn(Optional.of(credential));
        when(directory.authorities(userId)).thenReturn(new UserAuthorities(userId, "alice", "Alice A", "en", true,
                Set.of("REPORTING_MANAGER"), Set.of("ALL_BRANCHES", "REPORT_VIEW"), BRANCH));
        when(jwtService.createAccessToken(any(), any())).thenReturn("jwt-token");

        TokenResponse response = service.login(new LoginRequest("alice", "Passw0rd-ok-1", null, true), "JUnit");

        assertThat(response.user().branchId()).isNull();
        assertThat(response.user().headOffice()).isTrue();
        assertThat(response.user().homeBranchId()).isEqualTo(BRANCH);
    }

    @Test
    void headOfficeDefaultsToTheHomeBranch() {
        when(credentials.findByUsername("alice")).thenReturn(Optional.of(credential));
        when(directory.authorities(userId)).thenReturn(new UserAuthorities(userId, "alice", "Alice A", "en", true,
                Set.of("SUPER_ADMIN"), Set.of("ALL_BRANCHES"), BRANCH));
        when(jwtService.createAccessToken(any(), any())).thenReturn("jwt-token");

        TokenResponse response = service.login(new LoginRequest("alice", "Passw0rd-ok-1"), "JUnit");

        assertThat(response.user().branchId()).isEqualTo(BRANCH);
    }
}
