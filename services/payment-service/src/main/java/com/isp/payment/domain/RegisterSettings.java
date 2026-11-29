package com.isp.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "register_settings")
@Getter
@Setter
@NoArgsConstructor
public class RegisterSettings {
    @Id
    private short id = 1;
    private boolean requireShiftForCash;
    private BigDecimal varianceTolerance = new BigDecimal("5.00");
}
