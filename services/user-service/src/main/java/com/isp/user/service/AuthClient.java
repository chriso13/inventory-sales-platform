package com.isp.user.service;

import com.isp.common.web.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Calls auth-service internal endpoints; translates failures into BusinessExceptions. */
@Component
public class AuthClient {

    private static final Logger log = LoggerFactory.getLogger(AuthClient.class);
    private static final String BASE = "http://auth-service/internal/credentials";
    private final RestClient client;

    public AuthClient(RestClient internalRestClient) {
        this.client = internalRestClient;
    }

    public void createCredential(UUID userId, String username, String password, boolean mustChange) {
        send(() -> client.post().uri(BASE)
                .body(Map.of("userId", userId, "username", username, "password", password,
                        "mustChangePassword", mustChange))
                .retrieve().toBodilessEntity());
    }

    public void resetPassword(UUID userId, String password, boolean mustChange) {
        send(() -> client.put().uri(BASE + "/{id}/password", userId)
                .body(Map.of("password", password, "mustChangePassword", mustChange))
                .retrieve().toBodilessEntity());
    }

    public void setEnabled(UUID userId, boolean enabled) {
        send(() -> client.put().uri(BASE + "/{id}/enabled", userId)
                .body(Map.of("enabled", enabled))
                .retrieve().toBodilessEntity());
    }

    private void send(Supplier<?> call) {
        try {
            call.get();
        } catch (HttpClientErrorException.Conflict e) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.username");
        } catch (RestClientException e) {
            log.error("auth-service call failed: {}", e.getMessage());
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.upstream_unavailable");
        }
    }
}
