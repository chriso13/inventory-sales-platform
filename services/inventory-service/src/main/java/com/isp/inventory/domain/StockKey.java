package com.isp.inventory.domain;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

/** Identity of a stock row: one row per product per branch. */
@Getter
@NoArgsConstructor
@EqualsAndHashCode
public class StockKey implements Serializable {
    private UUID branchId;
    private UUID productId;

    public StockKey(UUID branchId, UUID productId) {
        this.branchId = branchId;
        this.productId = productId;
    }
}
