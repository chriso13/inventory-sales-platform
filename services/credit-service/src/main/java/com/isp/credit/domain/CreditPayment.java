package com.isp.credit.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "credit_payments")
@Getter
@Setter
@NoArgsConstructor
public class CreditPayment {
    @Id
    private UUID id = UUID.randomUUID();
    private String reference;
    private UUID accountId;
    private UUID branchId;
    private UUID customerId;
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    private PaymentMethod method;
    @Enumerated(EnumType.STRING)
    private PaymentStatus status = PaymentStatus.PENDING;
    private boolean fullPayment;
    private String idempotencyKey;
    private String checkNumber;
    private String checkBank;
    private String cardIntentId;
    private String failureReason;
    private BigDecimal remainingAfter;
    private String createdBy;
    private String createdByName;
    private Instant createdAt = Instant.now();
    private Instant completedAt;
}
