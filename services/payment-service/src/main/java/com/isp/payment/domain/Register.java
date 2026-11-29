package com.isp.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "registers")
@Getter
@Setter
@NoArgsConstructor
public class Register {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID branchId;
    private String name;
    private boolean active = true;
    private Instant createdAt = Instant.now();
}
