package com.isp.purchasing.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "supplier_payments")
@Getter
@Setter
@NoArgsConstructor
public class SupplierPayment {
    @Id
    private UUID id = UUID.randomUUID();
    private String number;
    private UUID billId;
    private UUID branchId;
    private BigDecimal amount;
    private String method;
    private LocalDate paidOn;
    private String reference;
    private String paidBy;
    private String paidByName;
    private Instant createdAt = Instant.now();
    private boolean voided;
    private String voidReason;
    private String voidedByName;
    private Instant voidedAt;
}
