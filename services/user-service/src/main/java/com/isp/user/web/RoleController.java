package com.isp.user.web;

import com.isp.user.service.RoleService;
import com.isp.user.web.Dtos.CreateRoleRequest;
import com.isp.user.web.Dtos.PermissionDto;
import com.isp.user.web.Dtos.PermissionsRequest;
import com.isp.user.web.Dtos.RoleDto;
import com.isp.user.web.Dtos.UpdateRoleRequest;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Roles and permissions")
public class RoleController {

    private final RoleService service;

    public RoleController(RoleService service) {
        this.service = service;
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAnyAuthority('ROLE_MANAGE','USER_MANAGE')")
    public List<RoleDto> list() {
        return service.list();
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAnyAuthority('ROLE_MANAGE','USER_MANAGE')")
    public List<PermissionDto> permissions() {
        return service.listPermissions();
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public RoleDto create(@Valid @RequestBody CreateRoleRequest request) {
        return service.create(request);
    }

    @PutMapping("/roles/{id}")
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public RoleDto update(@PathVariable UUID id, @Valid @RequestBody UpdateRoleRequest request) {
        return service.updateDescription(id, request.description());
    }

    @PutMapping("/roles/{id}/permissions")
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public RoleDto setPermissions(@PathVariable UUID id, @Valid @RequestBody PermissionsRequest request) {
        return service.setPermissions(id, request.permissions());
    }

    @DeleteMapping("/roles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
