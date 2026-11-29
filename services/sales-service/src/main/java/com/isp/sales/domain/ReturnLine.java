package com.isp.sales.domain;

import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Embeddable
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ReturnLine {
    private UUID productId;
    private int quantity;
    private String unit = "UNIT";

    public ReturnLine(UUID productId, int quantity) {
        this(productId, quantity, "UNIT");
    }
}
