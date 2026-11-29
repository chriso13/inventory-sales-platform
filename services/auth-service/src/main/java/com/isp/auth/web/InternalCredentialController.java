package com.isp.auth.web;

import com.isp.auth.service.CredentialAdminService;
import com.isp.auth.web.Dtos.CreateCredentialRequest;
import com.isp.auth.web.Dtos.EnabledRequest;
import com.isp.auth.web.Dtos.PasswordRequest;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Service-to-service only (not routed by the gateway, requires X-Internal-Key). */
@RestController
@RequestMapping("/internal/credentials")
@Hidden
public class InternalCredentialController {

    private final CredentialAdminService service;

    public InternalCredentialController(CredentialAdminService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public void create(@Valid @RequestBody CreateCredentialRequest request) {
        service.create(request);
    }

    @PutMapping("/{userId}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable UUID userId, @Valid @RequestBody PasswordRequest request) {
        service.resetPassword(userId, request.password(), request.mustChangePassword());
    }

    @PutMapping("/{userId}/enabled")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setEnabled(@PathVariable UUID userId, @RequestBody EnabledRequest request) {
        service.setEnabled(userId, request.enabled());
    }
}
