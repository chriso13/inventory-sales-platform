package com.isp.reporting.service;

import com.isp.reporting.service.ReportData.ConversionData;
import com.isp.reporting.service.ReportData.ConversionRow;
import com.isp.reporting.service.ReportData.InventorySummary;
import com.isp.reporting.service.ReportData.LowStockRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/** Current stock and valuation from inventory-service (a point-in-time snapshot taken when the report is built). */
@Component
public class InventoryClient {

    private static final Logger log = LoggerFactory.getLogger(InventoryClient.class);

    record StockRow(String sku, String name, int onHand, int reserved, int minLevel, BigDecimal averageCost,
                    BigDecimal value, UUID branchId) {
        StockRow(String sku, String name, int onHand, int reserved, int minLevel, BigDecimal averageCost,
                 BigDecimal value) {
            this(sku, name, onHand, reserved, minLevel, averageCost, value, null);
        }
    }

    private final RestClient client;

    public InventoryClient(RestClient internalRestClient) {
        this.client = internalRestClient;
    }

    /** @return null if inventory-service is not reachable: the report is still produced, without that section. */
    public InventorySummary snapshot() {
        return snapshot(null);
    }

    /** @param branchId only this branch's stock; null = every branch (amounts in different currencies: avoid) */
    public InventorySummary snapshot(UUID branchId) {
        try {
            String url = "http://inventory-service/internal/inventory/snapshot"
                    + (branchId == null ? "" : "?branchId=" + branchId);
            List<StockRow> rows = client.get().uri(url)
                    .retrieve().body(new ParameterizedTypeReference<List<StockRow>>() { });
            if (rows == null) {
                return null;
            }
            return summarize(rows);
        } catch (Exception e) {
            log.warn("Inventory snapshot unavailable: {}", e.toString());
            return null;
        }
    }

    private record ConversionRowIn(String number, String sku, String name, int cases, int unitsPerCase, int unitsAdded,
                                   String performedBy, java.time.Instant at, UUID branchId) { }

    private record ConversionSummaryIn(long count, long cases, long unitsAdded, List<ConversionRowIn> rows) { }

    /**
     * Stock now plus the wholesale-to-retail conversions of the report period (start to end, both days included, in the
     * report time zone). The conversions are left out (null) when they cannot be read; the rest of the report is unaffected.
     */
    public InventorySummary snapshot(UUID branchId, LocalDate start, LocalDate end, ZoneId zone) {
        InventorySummary base = snapshot(branchId);
        if (base == null) {
            return null;
        }
        try {
            var from = start.atStartOfDay(zone).toInstant();
            var to = end.plusDays(1).atStartOfDay(zone).toInstant();
            String url = "http://inventory-service/internal/inventory/conversions/summary?from=" + from + "&to=" + to
                    + (branchId == null ? "" : "&branchId=" + branchId);
            ConversionSummaryIn c = client.get().uri(url).retrieve().body(ConversionSummaryIn.class);
            if (c == null) {
                return base;
            }
            DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone);
            List<ConversionRow> rows = c.rows() == null ? List.of() : c.rows().stream()
                    .map(r -> new ConversionRow(r.number(), r.sku(), r.name(), r.cases(), r.unitsPerCase(), r.unitsAdded(),
                            r.performedBy(), f.format(r.at()))).toList();
            return new InventorySummary(base.products(), base.units(), base.value(), base.outOfStock(), base.lowStock(),
                    new ConversionData(c.count(), c.cases(), c.unitsAdded(), rows));
        } catch (Exception e) {
            log.warn("Conversion summary unavailable: {}", e.toString());
            return base;
        }
    }

    static InventorySummary summarize(List<StockRow> rows) {
        long units = rows.stream().mapToLong(StockRow::onHand).sum();
        BigDecimal value = rows.stream().map(StockRow::value).reduce(BigDecimal.ZERO, BigDecimal::add);
        long out = rows.stream().filter(r -> r.onHand() == 0).count();
        List<LowStockRow> low = rows.stream()
                .filter(r -> r.minLevel() > 0 && r.onHand() > 0 && r.onHand() <= r.minLevel())
                .sorted(Comparator.comparingInt(StockRow::onHand))
                .limit(25).map(r -> new LowStockRow(r.sku(), r.name(), r.onHand(), r.minLevel())).toList();
        return new InventorySummary(rows.size(), units, value, out, low);
    }
}
