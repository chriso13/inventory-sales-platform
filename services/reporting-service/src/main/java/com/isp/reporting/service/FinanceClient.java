package com.isp.reporting.service;

import com.isp.reporting.service.ReportData.PayableRow;
import com.isp.reporting.service.ReportData.ReceivableRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Payables, receivables and cash-register results from the services that own them. Each call fails soft (null). */
@Component
public class FinanceClient {

    private static final Logger log = LoggerFactory.getLogger(FinanceClient.class);

    /** Same shapes as the internal endpoints (only the fields used here). */
    record AgingRowIn(String currency, BigDecimal notDue, BigDecimal days1to30, BigDecimal days31to60,
                      BigDecimal days61to90, BigDecimal over90, BigDecimal total, int bills) { }

    record ReceivableIn(BigDecimal notDue, BigDecimal days1to30, BigDecimal days31to60, BigDecimal days61to90,
                        BigDecimal over90, BigDecimal total, int purchases) { }

    public record RegisterIn(UUID branchId, long shifts, BigDecimal over, BigDecimal shortage, long flagged,
                             long awaitingReview) { }

    private final RestClient client;

    public FinanceClient(RestClient internalRestClient) {
        this.client = internalRestClient;
    }

    public List<PayableRow> payables(LocalDate asOf) {
        try {
            List<AgingRowIn> rows = client.get().uri("http://purchasing-service/internal/payables/aging?asOf=" + asOf)
                    .retrieve().body(new ParameterizedTypeReference<List<AgingRowIn>>() { });
            return rows == null ? List.of() : rows.stream().map(r -> new PayableRow(r.currency(), r.notDue(),
                    r.days1to30(), r.days31to60(), r.days61to90(), r.over90(), r.total(), r.bills())).toList();
        } catch (Exception e) {
            log.warn("Payables unavailable: {}", e.toString());
            return null;
        }
    }

    public ReceivableRow receivables(LocalDate asOf) {
        try {
            ReceivableIn r = client.get().uri("http://credit-service/internal/credits/aging?asOf=" + asOf).retrieve()
                    .body(ReceivableIn.class);
            return r == null ? null : new ReceivableRow(r.notDue(), r.days1to30(), r.days31to60(), r.days61to90(),
                    r.over90(), r.total(), r.purchases());
        } catch (Exception e) {
            log.warn("Receivables unavailable: {}", e.toString());
            return null;
        }
    }

    public List<RegisterIn> registers(LocalDate from, LocalDate to, String zone) {
        try {
            List<RegisterIn> rows = client.get().uri("http://payment-service/internal/registers/summary?from=" + from
                            + "&to=" + to + "&zone=" + zone.replace("/", "%2F")).retrieve()
                    .body(new ParameterizedTypeReference<List<RegisterIn>>() { });
            return rows == null ? List.of() : rows;
        } catch (Exception e) {
            log.warn("Register results unavailable: {}", e.toString());
            return null;
        }
    }
}
