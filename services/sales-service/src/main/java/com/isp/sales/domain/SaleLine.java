package com.isp.sales.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "sale_lines")
@Getter
@Setter
@NoArgsConstructor
public class SaleLine {

    @Id
    private UUID id = UUID.randomUUID();
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sale_id")
    private Sale sale;
    private int lineNo;
    private UUID productId;
    private String sku;
    private String productName;
    private int quantity;
    /** UNIT or CASE: quantity, unitPrice and unitCost are per that unit. */
    private String unit = "UNIT";
    /** CASE lines: single units in one case when sold (for the receipt). */
    private Integer unitsPerCase;
    private BigDecimal unitPrice;
    private BigDecimal unitCost;
    private BigDecimal lineTotal;
    private int returnedQuantity;
}
