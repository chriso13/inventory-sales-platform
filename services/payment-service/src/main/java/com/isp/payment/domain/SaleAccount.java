package com.isp.payment.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** What a sale owes. Row-locked (pessimistic) by every payment operation on that sale. */
@Entity
@Table(name = "sale_accounts")
@Getter
@Setter
@NoArgsConstructor
public class SaleAccount {
    @Id
    private UUID saleId;
    private String saleNumber;
    private UUID customerId;
    private UUID branchId;
    private BigDecimal total;
    private String state = "OPEN";
    private String notified = "NONE";
    private Instant createdAt = Instant.now();

    /** Main Branch (sales that existed before branches). */
    public SaleAccount(UUID saleId, String saleNumber, UUID customerId, BigDecimal total) {
        this(saleId, saleNumber, customerId, total, UUID.fromString("00000000-0000-0000-0000-0000000000b1"));
    }

    public SaleAccount(UUID saleId, String saleNumber, UUID customerId, BigDecimal total, UUID branchId) {
        this.branchId = branchId;
        this.saleId = saleId;
        this.saleNumber = saleNumber;
        this.customerId = customerId;
        this.total = total;
    }

    public boolean isOpen() {
        return "OPEN".equals(state);
    }
}
