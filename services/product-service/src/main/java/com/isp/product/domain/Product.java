package com.isp.product.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "products")
@Getter
@Setter
@NoArgsConstructor
public class Product {
    @Id
    private UUID id = UUID.randomUUID();
    private String sku;
    private String barcode;
    private String name;
    private String description;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id")
    private Category category;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_id")
    private Supplier supplier;
    private BigDecimal purchasePrice;
    private BigDecimal sellingPrice;
    private BigDecimal wholesalePrice;
    @Enumerated(EnumType.STRING)
    private ProductType productType = ProductType.RETAIL;
    /** WHOLESALE only: single units in one case or box. */
    private Integer unitsPerCase;
    /** WHOLESALE only: selling price and cost of one whole case. */
    private BigDecimal casePrice;
    private BigDecimal caseCost;
    @jakarta.persistence.ElementCollection(fetch = FetchType.EAGER)
    @jakarta.persistence.CollectionTable(name = "product_price_tiers", joinColumns = @JoinColumn(name = "product_id"))
    @jakarta.persistence.OrderBy("minQuantity ASC")
    private java.util.List<PriceTier> priceTiers = new java.util.ArrayList<>();
    private String imageUrl;
    @Enumerated(EnumType.STRING)
    private ProductStatus status = ProductStatus.ACTIVE;
    private Instant deletedAt;
    private Instant createdAt;
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
