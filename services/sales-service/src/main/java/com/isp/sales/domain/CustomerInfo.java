package com.isp.sales.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer_info")
@Getter
@Setter
@NoArgsConstructor
public class CustomerInfo {
    @Id
    private UUID customerId;
    private String customerNumber;
    private String displayName;
    private boolean active;
    private String priceLevel = "RETAIL";
    private Instant updatedAt = Instant.now();

    public CustomerInfo(UUID customerId) {
        this.customerId = customerId;
    }
}
