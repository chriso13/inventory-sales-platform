package com.isp.credit.domain;

import jakarta.persistence.Column;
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

/** One line of the ledger. Rows are only ever inserted (a database trigger rejects UPDATE and DELETE). */
@Entity
@Table(name = "credit_transactions")
@Getter
@Setter
@NoArgsConstructor
public class CreditTransaction {
    @Id
    private UUID id = UUID.randomUUID();
    @Column(insertable = false, updatable = false)
    private Long seq;
    private UUID accountId;
    private UUID branchId;
    @Enumerated(EnumType.STRING)
    private TransactionType type;
    private BigDecimal amount;
    private BigDecimal outstandingAfter;
    private BigDecimal availableAfter;
    private BigDecimal limitAfter;
    @Enumerated(EnumType.STRING)
    private CreditStatus statusAfter;
    private UUID referenceId;
    private String referenceNumber;
    private String description;
    private String createdBy;
    private String createdByName;
    private Instant createdAt = Instant.now();
}
