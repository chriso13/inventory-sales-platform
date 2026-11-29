package com.isp.credit.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Entity
@Table(name = "customer_refs")
@Getter
@Setter
@NoArgsConstructor
public class CustomerRef {
    @Id
    private UUID customerId;
    private String customerNumber;
    private String displayName;
    private String email;
    private boolean active = true;
}
