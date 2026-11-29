package com.isp.purchasing.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "supplier_bills")
@Getter
@Setter
@NoArgsConstructor
public class SupplierBill {
    @Id
    private UUID id = UUID.randomUUID();
    private String number;
    private UUID branchId;
    private UUID supplierId;
    private String supplierName;
    private UUID poId;
    private String poNumber;
    private String supplierInvoiceNo;
    private String currency;
    private LocalDate invoiceDate;
    private LocalDate dueDate;
    private BigDecimal subtotal;
    private BigDecimal tax = BigDecimal.ZERO;
    private BigDecimal total;
    private BigDecimal amountPaid = BigDecimal.ZERO;
    private BigDecimal receivedValue;
    @Enumerated(EnumType.STRING)
    private BillStatus status = BillStatus.OPEN;
    private String notes;
    private String voidReason;
    private String createdBy;
    private String createdByName;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    public BigDecimal outstanding() {
        return total.subtract(amountPaid);
    }

    public boolean overdue(LocalDate today) {
        return (status == BillStatus.OPEN || status == BillStatus.PARTIALLY_PAID) && dueDate.isBefore(today);
    }

    /** Open, partly paid or paid, from the amounts (a voided bill stays void). */
    public void refreshStatus() {
        if (status == BillStatus.VOID) {
            return;
        }
        status = amountPaid.signum() == 0 ? BillStatus.OPEN
                : amountPaid.compareTo(total) >= 0 ? BillStatus.PAID : BillStatus.PARTIALLY_PAID;
    }
}
