package com.isp.inventory.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "stock_transfers")
@Getter
@Setter
@NoArgsConstructor
public class StockTransfer {
    @Id
    private UUID id = UUID.randomUUID();
    private String number;
    private UUID fromBranchId;
    private UUID toBranchId;
    @Enumerated(EnumType.STRING)
    private TransferStatus status = TransferStatus.REQUESTED;
    private String notes;
    private String rejectReason;
    private String requestedBy;
    private Instant requestedAt = Instant.now();
    private String approvedBy;
    private Instant approvedAt;
    private String receivedBy;
    private Instant receivedAt;
    private Instant updatedAt = Instant.now();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "stock_transfer_lines", joinColumns = @JoinColumn(name = "transfer_id"))
    private List<TransferLine> lines = new ArrayList<>();

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
