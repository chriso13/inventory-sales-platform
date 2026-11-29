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
@Table(name = "po_lines")
@Getter
@Setter
@NoArgsConstructor
public class PoLine {
    @Id
    private UUID id = UUID.randomUUID();
    private int lineNo;
    private UUID productId;
    private String sku;
    private String name;
    private int quantityOrdered;
    private int quantityReceived;
    private BigDecimal unitCost;

    public int remaining() {
        return quantityOrdered - quantityReceived;
    }
}
