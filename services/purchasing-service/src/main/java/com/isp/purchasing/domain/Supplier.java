package com.isp.purchasing.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** A supplier is shared by the whole business; each purchase order is placed by one branch. */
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
    private String taxId;
    /** Currency the supplier invoices in; empty = the ordering branch's currency. */
    private String currency;
    /** Days after the invoice date the supplier expects payment (used by accounts payable). */
    private int paymentTermsDays = 30;
    private String notes;
    private boolean active = true;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
}
