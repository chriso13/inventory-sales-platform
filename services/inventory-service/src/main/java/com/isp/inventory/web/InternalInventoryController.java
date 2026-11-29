package com.isp.inventory.web;

import com.isp.inventory.repo.StockItemRepository;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Service-to-service only (not routed by the gateway, requires X-Internal-Key). Used by reporting-service. */
@RestController
@RequestMapping("/internal/inventory")
@Hidden
public class InternalInventoryController {

    /** onHand counts single units; caseOnHand counts cases of a wholesale product. value includes the cases. */
    public record StockRow(UUID branchId, String sku, String name, int onHand, int reserved, int minLevel, BigDecimal averageCost,
                           BigDecimal value, int caseOnHand, BigDecimal caseValue) { }

    public record ConversionRow(String number, String sku, String name, int cases, int unitsPerCase, int unitsAdded,
                                String performedBy, java.time.Instant at, UUID branchId) { }

    public record ConversionSummary(long count, long cases, long unitsAdded, List<ConversionRow> rows) { }

    private final StockItemRepository items;
    private final com.isp.inventory.repo.StockConversionRepository conversions;

    public InternalInventoryController(StockItemRepository items,
                                       com.isp.inventory.repo.StockConversionRepository conversions) {
        this.items = items;
        this.conversions = conversions;
    }

    /** Wholesale-to-retail conversions between two instants (reports). rows is limited to the latest 50. */
    @GetMapping("/conversions/summary")
    @Transactional(readOnly = true)
    public ConversionSummary conversionSummary(@RequestParam java.time.Instant from, @RequestParam java.time.Instant to,
                                               @RequestParam(required = false) UUID branchId) {
        var all = conversions.inPeriod(branchId, from, to);
        return new ConversionSummary(all.size(), all.stream().mapToLong(c -> c.getCasesConverted()).sum(),
                all.stream().mapToLong(c -> c.getUnitsAdded()).sum(),
                all.stream().limit(50).map(c -> new ConversionRow(c.getNumber(), c.getSku(), c.getProductName(),
                        c.getCasesConverted(), c.getUnitsPerCase(), c.getUnitsAdded(), c.getPerformedBy(), c.getCreatedAt(),
                        c.getBranchId())).toList());
    }

    /** Current stock of every active product (of one branch when branchId is given, else all branches) with its valuation (on hand x average cost). */
    @GetMapping("/snapshot")
    @Transactional(readOnly = true)
    public List<StockRow> snapshot(@RequestParam(required = false) UUID branchId) {
        return items.findAll().stream().filter(s -> s.isActive() && s.isAssigned())
                .filter(s -> branchId == null || branchId.equals(s.getBranchId()))
                .map(s -> new StockRow(s.getBranchId(), s.getSku(), s.getProductName(), s.getQuantityOnHand(), s.getReservedQuantity(),
                        s.getMinStockLevel(), s.getAverageCost(), s.stockValue().add(s.caseStockValue()), s.getCaseOnHand(),
                        s.caseStockValue()))
                .toList();
    }
}
