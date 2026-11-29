package com.isp.auth.web;

import com.isp.auth.service.AuthService;
import com.isp.auth.web.Dtos.ChangePasswordRequest;
import com.isp.auth.web.Dtos.LoginRequest;
import com.isp.auth.web.Dtos.RefreshRequest;
import com.isp.auth.web.Dtos.SwitchBranchRequest;
import com.isp.auth.web.Dtos.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in with username and password")
    public TokenResponse login(@Valid @RequestBody LoginRequest request,
                               @RequestHeader(value = "User-Agent", required = false) String userAgent) {
        return authService.login(request, userAgent);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Exchange a refresh token for a new access + refresh token pair (rotation)")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request,
                                 @RequestHeader(value = "User-Agent", required = false) String userAgent) {
        return authService.refresh(request.refreshToken(), userAgent);
    }

    @PostMapping("/switch-branch")
    @Operation(summary = "Head office only: work in another branch, or in All branches (read-only), without signing in again")
    public TokenResponse switchBranch(@Valid @RequestBody SwitchBranchRequest request,
                                      @RequestHeader(value = "User-Agent", required = false) String userAgent) {
        return authService.switchBranch(request.refreshToken(), request.branchId(), request.allBranches(), userAgent);
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke the session identified by the refresh token")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest request) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/change-password")
    @Operation(summary = "Change the signed-in user's password; all sessions are revoked")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                               Authentication authentication) {
        authService.changePassword(UUID.fromString(authentication.getName()), request);
        return ResponseEntity.noContent().build();
    }
}
