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
@Table(name = "purchase_orders")
@Getter
@Setter
@NoArgsConstructor
public class PurchaseOrder {
    @Id
    private UUID id = UUID.randomUUID();
    private String number;
    private UUID branchId;
    private UUID supplierId;
    private String supplierName;
    private String currency;
    @Enumerated(EnumType.STRING)
    private PoStatus status = PoStatus.DRAFT;
    private LocalDate orderDate;
    private LocalDate expectedDate;
    private String notes;
    private BigDecimal subtotal = BigDecimal.ZERO;
    /** The total in the business currency at submission, the amount the approval limits are compared with. */
    private BigDecimal totalConverted;
    /** Comma separated, in order: BRANCH and/or HEAD_OFFICE. */
    private String approvalSteps;
    private int approvalIndex;
    private String createdBy;
    private String createdByName;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    private Instant submittedAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "po_id", nullable = false)
    @OrderBy("lineNo")
    private List<PoLine> lines = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "po_id", nullable = false)
    @OrderBy("decidedAt")
    private List<PoApproval> approvals = new ArrayList<>();

    public List<String> steps() {
        return approvalSteps == null || approvalSteps.isBlank() ? List.of() : List.of(approvalSteps.split(","));
    }

    /** The step waiting for a decision, or null when none. */
    public String currentStep() {
        List<String> s = steps();
        return status == PoStatus.PENDING_APPROVAL && approvalIndex < s.size() ? s.get(approvalIndex) : null;
    }

    public boolean fullyReceived() {
        return lines.stream().allMatch(l -> l.getQuantityReceived() >= l.getQuantityOrdered());
    }

    public boolean anyReceived() {
        return lines.stream().anyMatch(l -> l.getQuantityReceived() > 0);
    }
}
