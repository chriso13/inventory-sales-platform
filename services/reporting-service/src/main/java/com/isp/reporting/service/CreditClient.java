package com.isp.reporting.service;

import com.isp.reporting.service.ReportData.CreditData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;

/** Credit figures of a period from credit-service (balances are rebuilt from its ledger, so past periods are exact). */
@Component
public class CreditClient {

    private static final Logger log = LoggerFactory.getLogger(CreditClient.class);

    private final RestClient client;

    public CreditClient(RestClient internalRestClient) {
        this.client = internalRestClient;
    }

    /** @return null if credit-service is not reachable: the report is still produced, without that section. */
    public CreditData report(LocalDate from, LocalDate to) {
        try {
            return client.get().uri("http://credit-service/internal/credits/report?from=" + from + "&to=" + to)
                    .retrieve().body(CreditData.class);
        } catch (Exception e) {
            log.warn("Credit figures unavailable: {}", e.toString());
            return null;
        }
    }
}
