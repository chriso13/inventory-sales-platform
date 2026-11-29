package com.isp.auth.service;

import com.isp.common.contract.UserAuthorities;
import com.isp.common.web.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/** Synchronous call to user-service (resolved through Eureka) for the user's current roles and permissions. */
@Component
public class UserDirectoryClient {

    private static final Logger log = LoggerFactory.getLogger(UserDirectoryClient.class);
    private final RestClient client;

    public UserDirectoryClient(RestClient internalRestClient) {
        this.client = internalRestClient;
    }

    public UserAuthorities authorities(UUID userId) {
        try {
            UserAuthorities result = client.get()
                    .uri("http://user-service/internal/users/{id}/authorities", userId)
                    .retrieve()
                    .body(UserAuthorities.class);
            if (result == null) {
                throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.upstream_unavailable");
            }
            return result;
        } catch (HttpClientErrorException.NotFound e) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "error.invalid_credentials");
        } catch (RestClientException e) {
            log.error("user-service call failed: {}", e.getMessage());
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.upstream_unavailable");
        }
    }
}
