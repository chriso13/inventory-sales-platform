package com.isp.customer.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customers")
@Getter
@Setter
@NoArgsConstructor
public class Customer {

    @Id
    private UUID id = UUID.randomUUID();
    private String customerNumber;
    @Enumerated(EnumType.STRING)
    private CustomerType type = CustomerType.INDIVIDUAL;
    @Enumerated(EnumType.STRING)
    private PriceLevel priceLevel = PriceLevel.RETAIL;
    private String firstName;
    private String lastName;
    private String companyName;
    private String email;
    private String phone;
    private String addressLine;
    private String city;
    private String state;
    private String postalCode;
    private String country;
    private String notes;
    private boolean active = true;
    private BigDecimal totalSpent = BigDecimal.ZERO;
    private int orderCount;
    private Instant lastPurchaseAt;
    private Instant createdAt;
    private Instant updatedAt;
    @Version
    private long version;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public String displayName() {
        if (type == CustomerType.BUSINESS && companyName != null && !companyName.isBlank()) {
            return companyName;
        }
        return ((firstName == null ? "" : firstName) + " " + (lastName == null ? "" : lastName)).trim();
    }

    public void recordPurchase(BigDecimal amount, Instant when) {
        totalSpent = totalSpent.add(amount);
        orderCount++;
        if (lastPurchaseAt == null || when.isAfter(lastPurchaseAt)) {
            lastPurchaseAt = when;
        }
    }
}
