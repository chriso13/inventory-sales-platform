package com.isp.purchasing.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** "This product is available in this branch" (from product.events). Only such products can be ordered by the branch. */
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
    private boolean active = true;
    private Instant updatedAt = Instant.now();

    public ProductBranchInfo(UUID productId, UUID branchId) {
        this.productId = productId;
        this.branchId = branchId;
    }
}
