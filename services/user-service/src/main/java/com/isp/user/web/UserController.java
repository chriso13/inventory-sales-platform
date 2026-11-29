package com.isp.user.web;

import com.isp.user.service.UserService;
import com.isp.user.web.Dtos.CreateUserRequest;
import com.isp.user.web.Dtos.LanguageRequest;
import com.isp.user.web.Dtos.ResetPasswordRequest;
import com.isp.user.web.Dtos.RolesRequest;
import com.isp.user.web.Dtos.AssignmentDto;
import com.isp.user.web.Dtos.StatusRequest;
import com.isp.user.web.Dtos.TransferRequest;
import com.isp.user.web.Dtos.UpdateUserRequest;
import com.isp.user.web.Dtos.UserDto;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users")
public class UserController {

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public Page<UserDto> list(@RequestParam(required = false) String q, Pageable pageable) {
        return service.list(q, pageable);
    }

    @GetMapping("/me")
    public UserDto me(Authentication auth) {
        return service.get(UUID.fromString(auth.getName()));
    }

    @PatchMapping("/me/language")
    public UserDto setMyLanguage(@Valid @RequestBody LanguageRequest request, Authentication auth) {
        return service.setLanguage(UUID.fromString(auth.getName()), request.language());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserDto get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserDto create(@Valid @RequestBody CreateUserRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserDto update(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserDto setStatus(@PathVariable UUID id, @RequestBody StatusRequest request, Authentication auth) {
        return service.setActive(id, request.active(), UUID.fromString(auth.getName()));
    }

    @PutMapping("/{id}/roles")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserDto assignRoles(@PathVariable UUID id, @Valid @RequestBody RolesRequest request) {
        return service.assignRoles(id, request.roles());
    }

    @PutMapping("/{id}/branch")
    @PreAuthorize("hasAuthority('USER_TRANSFER')")
    public UserDto transfer(@PathVariable UUID id, @Valid @RequestBody TransferRequest request, Authentication auth) {
        return service.transfer(id, request.branchId(), request.reason(), auth.getName());
    }

    @GetMapping("/{id}/assignments")
    @PreAuthorize("hasAnyAuthority('USER_MANAGE','USER_TRANSFER')")
    public List<AssignmentDto> assignments(@PathVariable UUID id) {
        return service.assignmentsOf(id);
    }

    @PostMapping("/{id}/reset-password")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public ResponseEntity<Void> resetPassword(@PathVariable UUID id, @Valid @RequestBody ResetPasswordRequest request) {
        service.resetPassword(id, request.password());
        return ResponseEntity.noContent().build();
    }
}
