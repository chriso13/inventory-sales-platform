package com.isp.sales.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PriceTierInfo {
    @Column(name = "min_quantity")
    private int minQuantity;
    @Column(name = "unit_price")
    private BigDecimal unitPrice;
}
