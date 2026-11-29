package com.isp.product.domain;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

@Getter
@NoArgsConstructor
@EqualsAndHashCode
public class ProductBranchId implements Serializable {
    private UUID productId;
    private UUID branchId;

    public ProductBranchId(UUID productId, UUID branchId) {
        this.productId = productId;
        this.branchId = branchId;
    }
}
