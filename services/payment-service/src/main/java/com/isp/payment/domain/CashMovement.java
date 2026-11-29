package com.isp.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "cash_movements")
@Getter
@Setter
@NoArgsConstructor
public class CashMovement {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID shiftId;
    @Enumerated(EnumType.STRING)
    private MovementType type;
    private BigDecimal amount;
    private String reason;
    private String createdBy;
    private String createdByName;
    private Instant createdAt = Instant.now();
}
