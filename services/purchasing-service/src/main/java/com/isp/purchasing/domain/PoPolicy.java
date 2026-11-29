package com.isp.purchasing.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "po_policy")
@Getter
@Setter
@NoArgsConstructor
public class PoPolicy {
    @Id
    private short id = 1;
    @Column(name = "tier1_limit")
    private BigDecimal tier1Limit;
    @Column(name = "tier2_limit")
    private BigDecimal tier2Limit;
    private boolean allowSelfApproval;
    private String updatedBy;
    private Instant updatedAt = Instant.now();
}
