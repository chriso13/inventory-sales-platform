package com.isp.product.domain;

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
import java.time.Instant;
import java.util.UUID;

/** A product made available in one branch, with an optional branch price (null = business-wide price). */
@Entity
@Table(name = "product_branches")
@IdClass(ProductBranchId.class)
@Getter
@Setter
@NoArgsConstructor
public class ProductBranch {
    @Id
    private UUID productId;
    @Id
    private UUID branchId;
    private BigDecimal priceOverride;
    private boolean active = true;
    private Instant createdAt;
    private Instant updatedAt;

    public ProductBranch(UUID productId, UUID branchId) {
        this.productId = productId;
        this.branchId = branchId;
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
}
