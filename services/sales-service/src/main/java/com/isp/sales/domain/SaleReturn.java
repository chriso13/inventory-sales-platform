package com.isp.sales.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Goods taken back from a completed sale. Stock is restored at once; the refund follows from payment-service. */
@Entity
@Table(name = "sale_returns")
@Getter
@Setter
@NoArgsConstructor
public class SaleReturn {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID saleId;
    private BigDecimal amount;
    private String reason;
    @Enumerated(EnumType.STRING)
    private ReturnStatus status = ReturnStatus.REFUND_PENDING;
    private String failureReason;
    private String createdBy;
    private String createdByName;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "sale_return_lines", joinColumns = @JoinColumn(name = "return_id"))
    private List<ReturnLine> lines = new ArrayList<>();

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
