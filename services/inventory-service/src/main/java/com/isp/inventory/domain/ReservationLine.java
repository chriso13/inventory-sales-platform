package com.isp.inventory.domain;

import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Embeddable
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ReservationLine {
    private UUID productId;
    private int quantity;
    /** UNIT or CASE. */
    private String unit = "UNIT";

    public ReservationLine(UUID productId, int quantity) {
        this(productId, quantity, "UNIT");
    }

    public boolean forCases() {
        return "CASE".equals(unit);
    }
}
