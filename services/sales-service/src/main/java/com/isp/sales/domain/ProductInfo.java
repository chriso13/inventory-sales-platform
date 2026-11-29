package com.isp.sales.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Local copy of the product data the POS needs (price, name, availability for sale). */
@Entity
@Table(name = "product_info")
@Getter
@Setter
@NoArgsConstructor
public class ProductInfo {
    @Id
    private UUID productId;
    private String sku;
    private String barcode;
    private String name;
    private BigDecimal sellingPrice;
    private BigDecimal wholesalePrice;
    /** RETAIL or WHOLESALE. A wholesale product can also be sold by the case at casePrice. */
    private String productType = "RETAIL";
    private Integer unitsPerCase;
    private BigDecimal casePrice;
    private String imageUrl;
    @jakarta.persistence.ElementCollection(fetch = jakarta.persistence.FetchType.EAGER)
    @jakarta.persistence.CollectionTable(name = "product_info_tiers", joinColumns = @jakarta.persistence.JoinColumn(name = "product_id"))
    @jakarta.persistence.OrderBy("minQuantity ASC")
    private java.util.List<PriceTierInfo> priceTiers = new java.util.ArrayList<>();
    private boolean active;
    private Instant updatedAt = Instant.now();

    public boolean soldByCase() {
        return "WHOLESALE".equals(productType) && casePrice != null && unitsPerCase != null && unitsPerCase >= 2;
    }

    public ProductInfo(UUID productId) {
        this.productId = productId;
    }
}
