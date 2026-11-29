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
@Table(name = "goods_receipts")
@Getter
@Setter
@NoArgsConstructor
public class GoodsReceipt {
    @Id
    private UUID id = UUID.randomUUID();
    private String number;
    private UUID poId;
    private UUID branchId;
    private String poCurrency;
    private String branchCurrency;
    private BigDecimal rate;
    private String receivedBy;
    private String receivedByName;
    private Instant receivedAt = Instant.now();
    private String notes;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "receipt_id", nullable = false)
    private List<ReceiptLine> lines = new ArrayList<>();
}
