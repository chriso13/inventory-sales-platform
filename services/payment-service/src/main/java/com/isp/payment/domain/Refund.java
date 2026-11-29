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

@Entity
@Table(name = "payment_refunds")
@Getter
@Setter
@NoArgsConstructor
public class Refund {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID paymentId;
    private UUID saleId;
    private UUID branchId;
    private UUID shiftId;
    private UUID returnId;
    private BigDecimal amount;
    private String reason;
    private String gatewayRefundId;
    private String createdBy;
    private Instant createdAt = Instant.now();
}
