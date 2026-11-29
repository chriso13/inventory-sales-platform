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

@Entity
@Table(name = "receipt_lines")
@Getter
@Setter
@NoArgsConstructor
public class ReceiptLine {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID poLineId;
    private UUID productId;
    private String sku;
    private String name;
    private int quantity;
    private BigDecimal unitCost;
    private BigDecimal unitCostBranch;
}
