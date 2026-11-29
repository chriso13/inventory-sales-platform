package com.isp.product.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** From minQuantity units up, one unit costs unitPrice. */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PriceTier {
    @Column(name = "min_quantity")
    private int minQuantity;
    @Column(name = "unit_price")
    private BigDecimal unitPrice;
}
