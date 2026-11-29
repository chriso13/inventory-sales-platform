package com.isp.inventory.domain;

import jakarta.persistence.Embeddable;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

@Embeddable
@Getter
@Setter
@NoArgsConstructor
public class TransferLine {
    private UUID productId;
    private String sku;
    private String productName;
    private int quantity;
    /** Filled when the receiving branch confirms; may be lower than quantity (the difference is recorded). */
    private Integer receivedQuantity;
    /** Average cost of the sender at the moment the stock left. */
    private BigDecimal unitCost;

    public TransferLine(UUID productId, String sku, String productName, int quantity) {
        this.productId = productId;
        this.sku = sku;
        this.productName = productName;
        this.quantity = quantity;
    }
}
