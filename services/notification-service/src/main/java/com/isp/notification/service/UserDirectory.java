package com.isp.notification.service;

import com.isp.common.web.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

/** Asks user-service who holds a permission (so a role change takes effect at once). */
@Component
public class UserDirectory {

    private static final Logger log = LoggerFactory.getLogger(UserDirectory.class);

    public record UserContact(UUID id, String username, String fullName, String email, String language) { }

    private final RestClient client;

    public UserDirectory(RestClient internalRestClient) {
        this.client = internalRestClient;
    }

    /** @throws BusinessException 503 when user-service is not reachable (the event is then retried). */
    public List<UserContact> withPermission(String code) {
        try {
            List<UserContact> users = client.get().uri("http://user-service/internal/users/with-permission/" + code)
                    .retrieve().body(new ParameterizedTypeReference<List<UserContact>>() { });
            return users == null ? List.of() : users;
        } catch (Exception e) {
            log.warn("Could not load users with permission {}: {}", code, e.toString());
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.recipients_unavailable");
        }
    }
}
