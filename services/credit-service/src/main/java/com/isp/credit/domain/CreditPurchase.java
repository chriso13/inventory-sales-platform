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
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "credit_purchases")
@Getter
@Setter
@NoArgsConstructor
public class CreditPurchase {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID accountId;
    private UUID branchId;
    private UUID saleId;
    private String saleNumber;
    private BigDecimal amount;
    private BigDecimal remaining;
    @Enumerated(EnumType.STRING)
    private PurchaseStatus status = PurchaseStatus.OPEN;
    private Instant purchasedAt = Instant.now();
    private LocalDate dueDate;
    private String linesJson;
    private LocalDate lastRemindedOn;
    private BigDecimal writtenOff = BigDecimal.ZERO;
    private Instant writtenOffAt;
    private String writtenOffBy;
    private String writeOffReason;
    private String createdBy;
    private String createdByName;
}
