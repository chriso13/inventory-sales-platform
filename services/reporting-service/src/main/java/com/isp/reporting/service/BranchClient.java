package com.isp.reporting.service;

import com.isp.common.web.BusinessException;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Branches, the business currency and the manual exchange rates, from branch-service. */
@Component
public class BranchClient {

    /** Same shape as branch-service BranchDto (only what is needed here). */
    public record BranchInfo(UUID id, String code, String name, String currency, boolean main, boolean active) { }

    record BusinessInfo(String name, String defaultCurrency) { }

    record RateInfo(String from, String to, LocalDate date, BigDecimal rate, boolean inverse) { }

    private final RestClient client;

    public BranchClient(RestClient internalRestClient) {
        this.client = internalRestClient;
    }

    public BranchInfo branch(UUID id) {
        try {
            BranchInfo b = client.get().uri("http://branch-service/internal/branches/{id}", id).retrieve()
                    .body(BranchInfo.class);
            if (b == null) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.branch_unavailable");
            }
            return b;
        } catch (HttpClientErrorException.NotFound e) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.branch_unavailable");
        } catch (RestClientException e) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.upstream_unavailable");
        }
    }

    public List<BranchInfo> branches() {
        try {
            List<BranchInfo> all = client.get().uri("http://branch-service/internal/branches").retrieve()
                    .body(new ParameterizedTypeReference<List<BranchInfo>>() { });
            return all == null ? List.of() : all;
        } catch (RestClientException e) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.upstream_unavailable");
        }
    }

    /** The currency of the overall report. */
    public String defaultCurrency() {
        try {
            BusinessInfo b = client.get().uri("http://branch-service/internal/branches/business").retrieve()
                    .body(BusinessInfo.class);
            if (b == null || b.defaultCurrency() == null) {
                throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.upstream_unavailable");
            }
            return b.defaultCurrency();
        } catch (RestClientException e) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.upstream_unavailable");
        }
    }

    /** Multiply an amount in {@code from} by this to get {@code to}, using the rate in force on {@code date}. */
    public BigDecimal rate(String from, String to, LocalDate date) {
        if (from.equalsIgnoreCase(to)) {
            return BigDecimal.ONE;
        }
        try {
            RateInfo r = client.get().uri("http://branch-service/internal/branches/rate?from={f}&to={t}&date={d}",
                    from, to, date).retrieve().body(RateInfo.class);
            if (r == null || r.rate() == null) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.report_rate_missing", from, to, date);
            }
            return r.rate();
        } catch (HttpClientErrorException.NotFound e) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.report_rate_missing", from, to, date);
        } catch (RestClientException e) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.upstream_unavailable");
        }
    }
}
