package com.isp.user.web;

import com.isp.common.contract.UserAuthorities;
import com.isp.user.repo.UserRepository;
import com.isp.user.service.UserService;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Service-to-service only (not routed by the gateway, requires X-Internal-Key). */
@RestController
@RequestMapping("/internal/users")
@Hidden
public class InternalUserController {

    /** Minimal view for other services (e.g. who receives scheduled reports). */
    public record UserContact(UUID id, String username, String fullName, String email, String language) { }

    private final UserService service;
    private final UserRepository users;

    public InternalUserController(UserService service, UserRepository users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping("/with-permission/{code}")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<UserContact> withPermission(@PathVariable String code) {
        return users.findActiveWithPermission(code).stream()
                .map(u -> new UserContact(u.getId(), u.getUsername(), u.getFullName(), u.getEmail(), u.getLanguage()))
                .toList();
    }

    @GetMapping("/{id}/authorities")
    public UserAuthorities authorities(@PathVariable UUID id) {
        return service.authorities(id);
    }
}
