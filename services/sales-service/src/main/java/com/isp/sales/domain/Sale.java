package com.isp.sales.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "sales")
@Getter
@Setter
@NoArgsConstructor
public class Sale {

    @Id
    private UUID id = UUID.randomUUID();
    private UUID branchId;
    private String saleNumber;
    private String idempotencyKey;
    @Enumerated(EnumType.STRING)
    private SaleStatus status = SaleStatus.PENDING_STOCK;
    private UUID customerId;
    private String customerName;
    private BigDecimal subtotal;
    private BigDecimal discountAmount;
    private BigDecimal taxAmount;
    private BigDecimal total;
    private BigDecimal refundedAmount = BigDecimal.ZERO;
    private String notes;
    private String cashierId;
    private String cashierName;
    private boolean paid;
    private boolean onCredit;
    private java.time.LocalDate creditDueDate;
    private boolean commitRequested;
    private boolean stockCommitted;
    private String failureReason;
    private String cancelReason;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant completedAt;
    private Instant cancelledAt;
    @Version
    private long version;

    @OneToMany(mappedBy = "sale", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo")
    private List<SaleLine> lines = new ArrayList<>();

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public void addLine(SaleLine line) {
        line.setSale(this);
        line.setLineNo(lines.size() + 1);
        lines.add(line);
    }
}
