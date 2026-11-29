package com.isp.inventory.web;

import com.isp.inventory.domain.MovementType;
import com.isp.inventory.domain.StockConversion;
import com.isp.inventory.domain.StockItem;
import com.isp.inventory.domain.StockMovement;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    /**
     * quantityOnHand and availableQuantity count single retail units. For a WHOLESALE product caseOnHand counts cases and
     * caseUnits is what those cases represent in single units (cases x unitsPerCase). stockValue includes the cases.
     */
    public record StockItemDto(UUID branchId, UUID productId, String sku, String productName, boolean active, int quantityOnHand,
                               int reservedQuantity, int availableQuantity, int minStockLevel,
                               BigDecimal averageCost, BigDecimal stockValue, String status,
                               String productType, Integer unitsPerCase, int caseOnHand, long caseUnits,
                               BigDecimal caseAverageCost, int caseAvailable) {
        public static StockItemDto from(StockItem s) {
            String status = s.getQuantityOnHand() == 0 && s.getCaseOnHand() == 0 ? "OUT_OF_STOCK"
                    : s.getQuantityOnHand() == 0 ? "IN_STOCK"
                    : (s.getMinStockLevel() > 0 && s.getQuantityOnHand() <= s.getMinStockLevel()) ? "LOW_STOCK"
                    : "IN_STOCK";
            return new StockItemDto(s.getBranchId(), s.getProductId(), s.getSku(), s.getProductName(), s.isActive(),
                    s.getQuantityOnHand(), s.getReservedQuantity(), s.available(), s.getMinStockLevel(),
                    s.getAverageCost(), s.stockValue().add(s.caseStockValue()), status,
                    s.getProductType(), s.getUnitsPerCase(), s.getCaseOnHand(), s.caseUnits(), s.getCaseAverageCost(), s.caseAvailable());
        }
    }

    /** unit is UNIT or CASE: what quantityDelta and balanceAfter count (cases for case movements). */
    public record MovementDto(UUID id, UUID branchId, UUID productId, String sku, MovementType type, int quantityDelta,
                              BigDecimal unitCost, int balanceAfter, String reference, String reason,
                              String performedBy, Instant createdAt, String unit) {
        public static MovementDto from(StockMovement m) {
            return new MovementDto(m.getId(), m.getBranchId(), m.getProductId(), m.getSku(), m.getType(), m.getQuantityDelta(),
                    m.getUnitCost(), m.getBalanceAfter(), m.getReference(), m.getReason(), m.getPerformedBy(),
                    m.getCreatedAt(), m.getUnit());
        }
    }

    public record DashboardDto(long totalProducts, long totalStockUnits, long lowStockProducts,
                               long outOfStockProducts, BigDecimal inventoryValue, List<MovementDto> recentMovements) { }

    public record StockInRequest(@NotNull UUID productId,
                                 @Min(1) @Max(1_000_000) int quantity,
                                 @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 4) BigDecimal unitCost,
                                 @Size(max = 100) String reference) { }

    public record StockOutRequest(@NotNull UUID productId,
                                  @Min(1) @Max(1_000_000) int quantity,
                                  @Size(max = 100) String reference,
                                  @Size(max = 300) String reason) { }

    public record AdjustmentRequest(@NotNull UUID productId,
                                    @Min(0) @Max(10_000_000) int newQuantity,
                                    @NotBlank @Size(max = 300) String reason) { }

    public record MinLevelRequest(@Min(0) @Max(1_000_000) int minStockLevel) { }

    // ---------- wholesale cases and conversion
    public record CaseStockInRequest(@NotNull UUID productId,
                                     @Min(1) @Max(1_000_000) int cases,
                                     @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 4) BigDecimal caseCost,
                                     @Size(max = 100) String reference) { }

    public record CaseAdjustmentRequest(@NotNull UUID productId,
                                        @Min(0) @Max(10_000_000) int newCases,
                                        @NotBlank @Size(max = 300) String reason) { }

    /** idempotencyKey: a new random value per confirmation dialog; the same key can never convert twice. */
    public record ConversionRequest(@NotNull UUID productId,
                                    @Min(1) @Max(1_000_000) int cases,
                                    @NotBlank @Size(min = 8, max = 100) String idempotencyKey,
                                    @Size(max = 300) String notes) { }

    public record ConversionDto(UUID id, String number, UUID branchId, UUID productId, String sku, String productName,
                                int casesConverted, int unitsPerCase, int unitsAdded, int wholesaleBefore,
                                int wholesaleAfter, int retailBefore, int retailAfter, String performedBy,
                                Instant createdAt, String notes, boolean replayed) {
        public static ConversionDto from(StockConversion c, boolean replayed) {
            return new ConversionDto(c.getId(), c.getNumber(), c.getBranchId(), c.getProductId(), c.getSku(),
                    c.getProductName(), c.getCasesConverted(), c.getUnitsPerCase(), c.getUnitsAdded(),
                    c.getWholesaleBefore(), c.getWholesaleAfter(), c.getRetailBefore(), c.getRetailAfter(),
                    c.getPerformedBy(), c.getCreatedAt(), c.getNotes(), replayed);
        }
    }
}
