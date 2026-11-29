package com.isp.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "register_shifts")
@Getter
@Setter
@NoArgsConstructor
public class RegisterShift {
    @Id
    private UUID id = UUID.randomUUID();
    private String number;
    private UUID registerId;
    private String registerName;
    private UUID branchId;
    @Enumerated(EnumType.STRING)
    private ShiftStatus status = ShiftStatus.OPEN;
    private String openedBy;
    private String openedByName;
    private Instant openedAt = Instant.now();
    private BigDecimal openingFloat;
    private String closedBy;
    private String closedByName;
    private Instant closedAt;
    private BigDecimal countedCash;
    private BigDecimal expectedCash;
    private BigDecimal variance;
    private String notes;
    private boolean reviewRequired;
    private String reviewedByName;
    private Instant reviewedAt;
    private String reviewNote;
}
