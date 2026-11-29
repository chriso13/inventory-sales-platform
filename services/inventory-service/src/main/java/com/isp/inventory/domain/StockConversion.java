package com.isp.inventory.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Audit record of one wholesale-to-retail conversion. Immutable: created once, never updated or deleted.
 * An internal transfer between two stock buckets of the same product; it is not a sale, a purchase or revenue.
 */
@Entity
@Table(name = "stock_conversions")
@Getter
@NoArgsConstructor
public class StockConversion {

    @Id
    private UUID id = UUID.randomUUID();
    private String number;
    private UUID branchId;
    private UUID productId;
    private String sku;
    private String productName;
    private int casesConverted;
    private int unitsPerCase;
    private int unitsAdded;
    private int wholesaleBefore;
    private int wholesaleAfter;
    private int retailBefore;
    private int retailAfter;
    private BigDecimal caseCost;
    private BigDecimal unitCost;
    private String idempotencyKey;
    private String notes;
    private String performedBy;
    private Instant createdAt = Instant.now();

    public StockConversion(String number, StockItem item, int casesConverted, int unitsPerCase, int unitsAdded,
                           int wholesaleBefore, int retailBefore, BigDecimal caseCost, BigDecimal unitCost,
                           String idempotencyKey, String notes, String performedBy) {
        this.number = number;
        this.branchId = item.getBranchId();
        this.productId = item.getProductId();
        this.sku = item.getSku();
        this.productName = item.getProductName();
        this.casesConverted = casesConverted;
        this.unitsPerCase = unitsPerCase;
        this.unitsAdded = unitsAdded;
        this.wholesaleBefore = wholesaleBefore;
        this.wholesaleAfter = wholesaleBefore - casesConverted;
        this.retailBefore = retailBefore;
        this.retailAfter = retailBefore + unitsAdded;
        this.caseCost = caseCost;
        this.unitCost = unitCost;
        this.idempotencyKey = idempotencyKey;
        this.notes = notes;
        this.performedBy = performedBy;
    }
}
