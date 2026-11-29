package com.isp.credit.domain;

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
import java.time.LocalDate;
import java.util.UUID;

/** Row-locked (pessimistic) by every operation that changes a balance. */
@Entity
@Table(name = "credit_accounts")
@Getter
@Setter
@NoArgsConstructor
public class CreditAccount {

    @Id
    private UUID id = UUID.randomUUID();
    private String accountNumber;
    private UUID customerId;
    private BigDecimal creditLimit;
    private BigDecimal outstanding = CreditMath.ZERO;
    private BigDecimal totalCreditUsed = CreditMath.ZERO;
    private BigDecimal totalRepaid = CreditMath.ZERO;
    private BigDecimal totalWrittenOff = CreditMath.ZERO;
    @Enumerated(EnumType.STRING)
    private CreditStatus status = CreditStatus.ACTIVE;
    private Instant approvedAt = Instant.now();
    private LocalDate expiresOn;
    private String approvedBy;
    private String notes;
    private int alertLevel;
    private Instant createdAt;
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public BigDecimal available() {
        return CreditMath.available(creditLimit, outstanding);
    }

    public boolean expired(LocalDate today) {
        return expiresOn != null && expiresOn.isBefore(today);
    }

    /** A credit purchase: more debt, less available credit. The caller has checked it fits. */
    public void addPurchase(BigDecimal amount) {
        outstanding = CreditMath.money(outstanding.add(amount));
        totalCreditUsed = CreditMath.money(totalCreditUsed.add(amount));
    }

    /** A successful repayment: less debt, the same amount of credit is available again. */
    public void addRepayment(BigDecimal amount) {
        outstanding = CreditMath.money(outstanding.subtract(amount));
        totalRepaid = CreditMath.money(totalRepaid.add(amount));
    }

    /** Bad debt: the unpaid amount is given up. It is not a repayment and not a reversal. */
    public void writeOff(BigDecimal amount) {
        outstanding = CreditMath.money(outstanding.subtract(amount));
        totalWrittenOff = CreditMath.money(totalWrittenOff.add(amount));
    }

    /** A purchase that is cancelled before anything was paid on it: the debt and the usage go away. */
    public void reversePurchase(BigDecimal amount) {
        outstanding = CreditMath.money(outstanding.subtract(amount));
        totalCreditUsed = CreditMath.money(totalCreditUsed.subtract(amount));
    }
}
