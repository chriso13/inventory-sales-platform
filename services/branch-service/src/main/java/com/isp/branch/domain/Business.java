package com.isp.branch.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "business")
@Getter
@Setter
@NoArgsConstructor
public class Business {
    public static final short ID = 1;

    @Id
    private short id = ID;
    private String name;
    @Enumerated(EnumType.STRING)
    private BusinessMode mode;
    private boolean multiBranch;
    private String defaultCurrency;
    private String updatedBy;
    private Instant updatedAt = Instant.now();
}
