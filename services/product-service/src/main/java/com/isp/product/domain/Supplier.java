package com.isp.product.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "suppliers")
@Getter
@Setter
@NoArgsConstructor
public class Supplier {
    @Id
    private UUID id = UUID.randomUUID();
    private String name;
    private String contactName;
    private String email;
    private String phone;
    private String address;
    private boolean active = true;
    private Instant createdAt = Instant.now();
}
