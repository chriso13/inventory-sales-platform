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

/** Local copy of the product data purchasing needs. */
@Entity
@Table(name = "product_info")
@Getter
@Setter
@NoArgsConstructor
public class ProductInfo {
    @Id
    private UUID productId;
    private String sku;
    private String name;
    private BigDecimal purchasePrice;
    private boolean active;
    private Instant updatedAt = Instant.now();

    public ProductInfo(UUID productId) {
        this.productId = productId;
    }
}
