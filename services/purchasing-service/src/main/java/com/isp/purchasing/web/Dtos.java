package com.isp.purchasing.web;

import com.isp.purchasing.domain.GoodsReceipt;
import com.isp.purchasing.domain.PoApproval;
import com.isp.purchasing.domain.PoLine;
import com.isp.purchasing.domain.PoPolicy;
import com.isp.purchasing.domain.PoStatus;
import com.isp.purchasing.domain.PurchaseOrder;
import com.isp.purchasing.domain.ReceiptLine;
import com.isp.purchasing.domain.BillStatus;
import com.isp.purchasing.domain.Supplier;
import com.isp.purchasing.domain.SupplierBill;
import com.isp.purchasing.domain.SupplierPayment;
import jakarta.validation.constraints.Email;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    /** The first seven fields are the ones the product screens already use. */
    public record SupplierDto(UUID id, String name, String contactName, String email, String phone, String address,
                              boolean active, String taxId, String currency, int paymentTermsDays, String notes) {
        public static SupplierDto from(Supplier s) {
            return new SupplierDto(s.getId(), s.getName(), s.getContactName(), s.getEmail(), s.getPhone(),
                    s.getAddress(), s.isActive(), s.getTaxId(), s.getCurrency(), s.getPaymentTermsDays(), s.getNotes());
        }
    }

    public record SupplierRequest(@NotBlank @Size(max = 150) String name, @Size(max = 120) String contactName,
                                  @Email @Size(max = 254) String email, @Size(max = 30) String phone,
                                  @Size(max = 300) String address, Boolean active, @Size(max = 40) String taxId,
                                  @Pattern(regexp = "|[A-Za-z]{3}", message = "must be a 3-letter currency code")
                                  String currency,
                                  @Min(0) @Max(365) Integer paymentTermsDays, @Size(max = 1000) String notes) { }

    // ---------------------------------------------------------------- purchase orders
    public record PoLineRequest(@NotNull UUID productId, @Min(1) int quantity,
                                /** Empty = the product's purchase price. */ @DecimalMin("0") BigDecimal unitCost) { }

    public record PoRequest(@NotNull UUID supplierId, LocalDate expectedDate, @Size(max = 1000) String notes,
                            @NotEmpty @Valid List<PoLineRequest> lines) { }

    public record CommentRequest(@Size(max = 500) String comment) { }

    public record ReceiveLineRequest(@NotNull UUID poLineId, @Min(1) int quantity) { }

    public record ReceiveRequest(@Size(max = 500) String notes, @NotEmpty @Valid List<ReceiveLineRequest> lines) { }

    public record PoLineDto(UUID id, int lineNo, UUID productId, String sku, String name, int quantityOrdered,
                            int quantityReceived, BigDecimal unitCost, BigDecimal lineTotal) {
        static PoLineDto from(PoLine l) {
            return new PoLineDto(l.getId(), l.getLineNo(), l.getProductId(), l.getSku(), l.getName(),
                    l.getQuantityOrdered(), l.getQuantityReceived(), l.getUnitCost(),
                    l.getUnitCost().multiply(BigDecimal.valueOf(l.getQuantityOrdered()))
                            .setScale(2, java.math.RoundingMode.HALF_UP));
        }
    }

    public record ApprovalDto(String step, String decision, String byName, Instant at, String comment) {
        static ApprovalDto from(PoApproval a) {
            return new ApprovalDto(a.getStep(), a.getDecision(), a.getByName(), a.getDecidedAt(), a.getComment());
        }
    }

    public record ReceiptLineDto(String sku, String name, int quantity, BigDecimal unitCost, BigDecimal unitCostBranch) {
        static ReceiptLineDto from(ReceiptLine l) {
            return new ReceiptLineDto(l.getSku(), l.getName(), l.getQuantity(), l.getUnitCost(), l.getUnitCostBranch());
        }
    }

    public record ReceiptDto(UUID id, String number, String receivedByName, Instant receivedAt, String poCurrency,
                             String branchCurrency, BigDecimal rate, String notes, List<ReceiptLineDto> lines) {
        public static ReceiptDto from(GoodsReceipt r) {
            return new ReceiptDto(r.getId(), r.getNumber(), r.getReceivedByName(), r.getReceivedAt(), r.getPoCurrency(),
                    r.getBranchCurrency(), r.getRate(), r.getNotes(),
                    r.getLines().stream().map(ReceiptLineDto::from).toList());
        }
    }

    public record PurchaseOrderDto(UUID id, String number, UUID branchId, UUID supplierId, String supplierName,
                                   String currency, PoStatus status, LocalDate orderDate, LocalDate expectedDate,
                                   String notes, BigDecimal subtotal, BigDecimal totalConverted, List<String> steps,
                                   String currentStep, String createdByName, Instant createdAt, Instant submittedAt,
                                   List<PoLineDto> lines, List<ApprovalDto> approvals, List<ReceiptDto> receipts) {
        public static PurchaseOrderDto from(PurchaseOrder p, List<GoodsReceipt> receipts) {
            return new PurchaseOrderDto(p.getId(), p.getNumber(), p.getBranchId(), p.getSupplierId(),
                    p.getSupplierName(), p.getCurrency(), p.getStatus(), p.getOrderDate(), p.getExpectedDate(),
                    p.getNotes(), p.getSubtotal(), p.getTotalConverted(), p.steps(), p.currentStep(),
                    p.getCreatedByName(), p.getCreatedAt(), p.getSubmittedAt(),
                    p.getLines().stream().map(PoLineDto::from).toList(),
                    p.getApprovals().stream().map(ApprovalDto::from).toList(),
                    receipts.stream().map(ReceiptDto::from).toList());
        }
    }

    /** List row: no lines. */
    public record PurchaseOrderSummaryDto(UUID id, String number, UUID branchId, String supplierName, String currency,
                                          PoStatus status, LocalDate orderDate, LocalDate expectedDate,
                                          BigDecimal subtotal, String currentStep, String createdByName) {
        public static PurchaseOrderSummaryDto from(PurchaseOrder p) {
            return new PurchaseOrderSummaryDto(p.getId(), p.getNumber(), p.getBranchId(), p.getSupplierName(),
                    p.getCurrency(), p.getStatus(), p.getOrderDate(), p.getExpectedDate(), p.getSubtotal(),
                    p.currentStep(), p.getCreatedByName());
        }
    }

    public record PolicyDto(BigDecimal tier1Limit, BigDecimal tier2Limit, boolean allowSelfApproval,
                            String currency) {
        public static PolicyDto from(PoPolicy p, String currency) {
            return new PolicyDto(p.getTier1Limit(), p.getTier2Limit(), p.isAllowSelfApproval(), currency);
        }
    }

    public record PolicyRequest(@NotNull @DecimalMin("0") BigDecimal tier1Limit,
                                @NotNull @DecimalMin("0") BigDecimal tier2Limit, boolean allowSelfApproval) { }

    /** Products the branch can order (assigned to it), with the default cost. */
    public record OrderableProductDto(UUID productId, String sku, String name, BigDecimal purchasePrice) { }

    // ------------------------------------------------------------------ accounts payable
    public record BillRequest(UUID purchaseOrderId, UUID supplierId, @NotBlank @Size(max = 60) String supplierInvoiceNo,
                              @Pattern(regexp = "[A-Z]{3}") String currency, @NotNull LocalDate invoiceDate,
                              LocalDate dueDate, @NotNull @DecimalMin("0.00") BigDecimal subtotal,
                              @DecimalMin("0.00") BigDecimal tax, @Size(max = 500) String notes) { }

    public record PayRequest(@NotNull @DecimalMin("0.01") BigDecimal amount,
                             @NotNull @Pattern(regexp = "CASH|CHECK|BANK_TRANSFER|CARD") String method,
                             LocalDate paidOn, @Size(max = 80) String reference) { }

    public record ReasonRequest(@NotBlank @Size(max = 300) String reason) { }

    public record BillPaymentDto(UUID id, String number, BigDecimal amount, String method, LocalDate paidOn,
                                 String reference, String paidByName, boolean voided, String voidReason) {
        public static BillPaymentDto from(SupplierPayment p) {
            return new BillPaymentDto(p.getId(), p.getNumber(), p.getAmount(), p.getMethod(), p.getPaidOn(),
                    p.getReference(), p.getPaidByName(), p.isVoided(), p.getVoidReason());
        }
    }

    public record BillSummaryDto(UUID id, String number, UUID branchId, UUID supplierId, String supplierName,
                                 String poNumber, String supplierInvoiceNo, String currency, LocalDate invoiceDate,
                                 LocalDate dueDate, BigDecimal total, BigDecimal amountPaid, BigDecimal outstanding,
                                 BillStatus status, boolean overdue, int daysOverdue) {
        public static BillSummaryDto from(SupplierBill b, LocalDate today) {
            boolean od = b.overdue(today);
            int days = od ? (int) java.time.temporal.ChronoUnit.DAYS.between(b.getDueDate(), today) : 0;
            return new BillSummaryDto(b.getId(), b.getNumber(), b.getBranchId(), b.getSupplierId(), b.getSupplierName(),
                    b.getPoNumber(), b.getSupplierInvoiceNo(), b.getCurrency(), b.getInvoiceDate(), b.getDueDate(),
                    b.getTotal(), b.getAmountPaid(), b.outstanding(), b.getStatus(), od, days);
        }
    }

    public record BillDto(BillSummaryDto summary, UUID poId, BigDecimal subtotal, BigDecimal tax,
                          BigDecimal receivedValue, String notes, String voidReason, String createdByName,
                          Instant createdAt, List<BillPaymentDto> payments) {
        public static BillDto from(SupplierBill b, List<SupplierPayment> payments, LocalDate today) {
            return new BillDto(BillSummaryDto.from(b, today), b.getPoId(), b.getSubtotal(), b.getTax(),
                    b.getReceivedValue(), b.getNotes(), b.getVoidReason(), b.getCreatedByName(), b.getCreatedAt(),
                    payments.stream().map(BillPaymentDto::from).toList());
        }
    }

    /** Amounts still owed in one currency, by how late they are. Currencies are never added together. */
    public record AgingRow(String currency, UUID supplierId, String supplierName, BigDecimal notDue,
                           BigDecimal days1to30, BigDecimal days31to60, BigDecimal days61to90, BigDecimal over90,
                           BigDecimal total, int bills) { }

    public record AgingDto(LocalDate asOf, List<AgingRow> suppliers, List<AgingRow> totals) { }

    /** Bills that can still be recorded against an order: received, with the value not yet billed. */
    public record BillableOrderDto(UUID id, String number, UUID supplierId, String supplierName, String currency,
                                   BigDecimal receivedValue, BigDecimal billedSubtotal, int paymentTermsDays) { }
}
