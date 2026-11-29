package com.isp.inventory.service;

import com.isp.common.web.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/** Asks branch-service whether a branch exists and is active. */
@Component
public class BranchClient {

    private static final Logger log = LoggerFactory.getLogger(BranchClient.class);

    /** Same shape as branch-service BranchDto (only what is needed here). */
    public record BranchInfo(UUID id, String code, String name, String currency, boolean main, boolean active) { }

    private final RestClient client;

    public BranchClient(RestClient internalRestClient) {
        this.client = internalRestClient;
    }

    /** Returns the branch, or fails with 409 error.branch_unavailable when it is unknown or inactive. */
    public BranchInfo requireActive(UUID branchId) {
        try {
            BranchInfo b = client.get().uri("http://branch-service/internal/branches/{id}", branchId)
                    .retrieve().body(BranchInfo.class);
            if (b == null || !b.active()) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.branch_unavailable");
            }
            return b;
        } catch (HttpClientErrorException.NotFound e) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.branch_unavailable");
        } catch (RestClientException e) {
            log.error("branch-service call failed: {}", e.getMessage());
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.upstream_unavailable");
        }
    }
}
