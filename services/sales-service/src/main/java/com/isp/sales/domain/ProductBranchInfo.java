package com.isp.sales.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Local copy of "this product is sold in this branch, at this branch price (null = business price)". */
@Entity
@Table(name = "product_branch_info")
@IdClass(ProductBranchInfoId.class)
@Getter
@Setter
@NoArgsConstructor
public class ProductBranchInfo {
    @Id
    private UUID productId;
    @Id
    private UUID branchId;
    private BigDecimal priceOverride;
    private boolean active = true;
    private Instant updatedAt = Instant.now();

    public ProductBranchInfo(UUID productId, UUID branchId) {
        this.productId = productId;
        this.branchId = branchId;
    }
}
