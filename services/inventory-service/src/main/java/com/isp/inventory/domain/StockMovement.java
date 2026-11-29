package com.isp.inventory.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Immutable ledger entry: every change of quantity produces exactly one movement. */
@Entity
@Table(name = "stock_movements")
@Getter
@NoArgsConstructor
public class StockMovement {

    @Id
    private UUID id = UUID.randomUUID();
    private UUID branchId;
    private UUID productId;
    private String sku;
    @Enumerated(EnumType.STRING)
    private MovementType type;
    private int quantityDelta;
    private BigDecimal unitCost;
    private int balanceAfter;
    /** UNIT or CASE: what quantityDelta and balanceAfter count. */
    private String unit = "UNIT";
    private String reference;
    private String reason;
    private String performedBy;
    private Instant createdAt = Instant.now();

    public StockMovement(StockItem item, MovementType type, int quantityDelta, BigDecimal unitCost,
                         String reference, String reason, String performedBy) {
        this.branchId = item.getBranchId();
        this.productId = item.getProductId();
        this.sku = item.getSku();
        this.type = type;
        this.quantityDelta = quantityDelta;
        this.unitCost = unitCost;
        this.unit = type.isCase() ? "CASE" : "UNIT";
        this.balanceAfter = type.isCase() ? item.getCaseOnHand() : item.getQuantityOnHand();
        this.reference = reference;
        this.reason = reason;
        this.performedBy = performedBy;
    }
}
