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
@Table(name = "po_approvals")
@Getter
@Setter
@NoArgsConstructor
public class PoApproval {
    @Id
    private UUID id = UUID.randomUUID();
    private String step;
    private String decision;
    private String byId;
    private String byName;
    private Instant decidedAt = Instant.now();
    private String comment;
}
