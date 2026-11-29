package com.isp.inventory.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/**
 * Stock of one product in one branch. available = onHand - reserved. Costing: moving weighted average.
 * Always load with a pessimistic lock before changing quantities.
 */
@Entity
@Table(name = "stock_items")
@IdClass(StockKey.class)
@Getter
@Setter
@NoArgsConstructor
public class StockItem {

    @Id
    private UUID branchId;
    @Id
    private UUID productId;
    private String sku;
    private String productName;
    private boolean active = true;
    /** The product is made available in this branch. Visible and sellable only when active and assigned. */
    private boolean assigned = true;
    private int quantityOnHand;
    private int reservedQuantity;
    private int minStockLevel;
    private BigDecimal averageCost = BigDecimal.ZERO.setScale(4);
    /** RETAIL or WHOLESALE (copied from the product). */
    private String productType = "RETAIL";
    /** WHOLESALE only: single units in one case. */
    private Integer unitsPerCase;
    /** WHOLESALE only: cases held (quantityOnHand stays the number of single retail units). */
    private int caseOnHand;
    /** Cases held for sales waiting for payment. */
    private int caseReserved;
    private BigDecimal caseAverageCost = BigDecimal.ZERO.setScale(4);
    private boolean lowStockAlerted;
    private Instant createdAt;
    private Instant updatedAt;

    public StockItem(UUID branchId, UUID productId, String sku, String productName, boolean active) {
        this.branchId = branchId;
        this.productId = productId;
        this.sku = sku;
        this.productName = productName;
        this.active = active;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public int available() {
        return quantityOnHand - reservedQuantity;
    }

    /** Stock in: recalculates the weighted average cost. */
    public void receive(int quantity, BigDecimal unitCost) {
        BigDecimal total = averageCost.multiply(BigDecimal.valueOf(quantityOnHand))
                .add(unitCost.multiply(BigDecimal.valueOf(quantity)));
        int newQuantity = quantityOnHand + quantity;
        averageCost = total.divide(BigDecimal.valueOf(newQuantity), 4, RoundingMode.HALF_UP);
        quantityOnHand = newQuantity;
    }

    /** Stock leaves at the current average cost (average is unchanged). */
    public void remove(int quantity) {
        quantityOnHand -= quantity;
    }

    /** Returned goods re-enter at the current average cost. */
    public void restock(int quantity) {
        quantityOnHand += quantity;
    }

    public BigDecimal stockValue() {
        return averageCost.multiply(BigDecimal.valueOf(quantityOnHand)).setScale(2, RoundingMode.HALF_UP);
    }

    public boolean isWholesale() {
        return "WHOLESALE".equals(productType) && unitsPerCase != null && unitsPerCase >= 2;
    }

    /** Cases received: recalculates the weighted average cost per case. */
    public void receiveCases(int cases, BigDecimal costPerCase) {
        BigDecimal total = caseAverageCost.multiply(BigDecimal.valueOf(caseOnHand))
                .add(costPerCase.multiply(BigDecimal.valueOf(cases)));
        int newCases = caseOnHand + cases;
        caseAverageCost = total.divide(BigDecimal.valueOf(newCases), 4, RoundingMode.HALF_UP);
        caseOnHand = newCases;
    }

    /** Cases leave at the current average cost (the average is unchanged). */
    public void removeCases(int cases) {
        caseOnHand -= cases;
    }

    public int caseAvailable() {
        return caseOnHand - caseReserved;
    }

    /** Returned cases re-enter at the current average cost per case. */
    public void restockCases(int cases) {
        caseOnHand += cases;
    }

    public BigDecimal caseStockValue() {
        return caseAverageCost.multiply(BigDecimal.valueOf(caseOnHand)).setScale(2, RoundingMode.HALF_UP);
    }

    /** Single units represented by the cases on hand (cases x units per case). */
    public long caseUnits() {
        return unitsPerCase == null ? 0 : (long) caseOnHand * unitsPerCase;
    }
}
