package com.isp.payment.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor
public class Payment {

    @Id
    private UUID id = UUID.randomUUID();
    private UUID saleId;
    private UUID branchId;
    private UUID shiftId;
    @Enumerated(EnumType.STRING)
    private PaymentMethod method;
    @Enumerated(EnumType.STRING)
    private PaymentStatus status;
    private BigDecimal amount;
    private BigDecimal refundedAmount = BigDecimal.ZERO;
    private String idempotencyKey;
    private BigDecimal cashTendered;
    private BigDecimal cashChange;
    private String checkNumber;
    private String checkBank;
    private String checkPayer;
    private String cardIntentId;
    private String cardFunding;
    private String failureReason;
    private String createdBy;
    private String createdByName;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant completedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public BigDecimal refundable() {
        return amount.subtract(refundedAmount);
    }
}
