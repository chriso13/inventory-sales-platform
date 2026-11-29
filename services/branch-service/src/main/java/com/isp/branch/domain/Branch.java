package com.isp.branch.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "branches")
@Getter
@Setter
@NoArgsConstructor
public class Branch {
    /** Created by migration V1; other services backfill existing rows with this id. */
    public static final UUID MAIN_ID = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    @Id
    private UUID id;
    private String code;
    private String name;
    private String address;
    private String phone;
    private String currency;
    private boolean main;
    private boolean active = true;
    private Instant createdAt;
    private Instant updatedAt;

    @PrePersist
    void onCreate() { createdAt = Instant.now(); updatedAt = createdAt; }

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }
}
