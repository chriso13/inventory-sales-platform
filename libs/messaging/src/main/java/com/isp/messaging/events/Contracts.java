package com.isp.messaging.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Payloads of the events exchanged between services (the "published language"). Evolve additively only. */
public final class Contracts {
    private Contracts() { }

    // ---- product.events ----
    /** From this quantity up, one unit costs unitPrice (quantity break). */
    public record PriceTier(int minQuantity, BigDecimal unitPrice) { }

    /**
     * productType is RETAIL or WHOLESALE (null in old events = RETAIL). For a WHOLESALE product unitsPerCase is the number
     * of single units in one case or box; casePrice and caseCost are per case. purchasePrice and sellingPrice are always per single unit.
     * imageUrl is the product picture (null = none).
     */
    public record ProductSnapshot(UUID productId, String sku, String barcode, String name, UUID categoryId,
                                  String categoryName, UUID supplierId, BigDecimal purchasePrice,
                                  BigDecimal sellingPrice, boolean active, BigDecimal wholesalePrice,
                                  List<PriceTier> priceTiers, String productType, Integer unitsPerCase,
                                  BigDecimal casePrice, BigDecimal caseCost, String imageUrl) {
        /** Without an image (older events and callers). */
        public ProductSnapshot(UUID productId, String sku, String barcode, String name, UUID categoryId,
                               String categoryName, UUID supplierId, BigDecimal purchasePrice,
                               BigDecimal sellingPrice, boolean active, BigDecimal wholesalePrice,
                               List<PriceTier> priceTiers, String productType, Integer unitsPerCase,
                               BigDecimal casePrice, BigDecimal caseCost) {
            this(productId, sku, barcode, name, categoryId, categoryName, supplierId, purchasePrice, sellingPrice,
                    active, wholesalePrice, priceTiers, productType, unitsPerCase, casePrice, caseCost, null);
        }

        public ProductSnapshot(UUID productId, String sku, String barcode, String name, UUID categoryId,
                               String categoryName, UUID supplierId, BigDecimal purchasePrice,
                               BigDecimal sellingPrice, boolean active) {
            this(productId, sku, barcode, name, categoryId, categoryName, supplierId, purchasePrice, sellingPrice,
                    active, null, List.of(), "RETAIL", null, null, null, null);
        }

        public ProductSnapshot(UUID productId, String sku, String barcode, String name, UUID categoryId,
                               String categoryName, UUID supplierId, BigDecimal purchasePrice,
                               BigDecimal sellingPrice, boolean active, BigDecimal wholesalePrice,
                               List<PriceTier> priceTiers) {
            this(productId, sku, barcode, name, categoryId, categoryName, supplierId, purchasePrice, sellingPrice,
                    active, wholesalePrice, priceTiers, "RETAIL", null, null, null, null);
        }
    }

    /**
     * A product was made available in one branch (or its branch price changed). priceOverride is null when the
     * branch uses the business-wide selling price. Published on product.events.
     */
    public record ProductBranchAssigned(UUID productId, UUID branchId, BigDecimal priceOverride,
                                        ProductSnapshot product) { }
    public record ProductBranchUnassigned(UUID productId, UUID branchId) { }

    // ---- sales.events -> inventory ----
    /** unit is UNIT (single retail units, the default) or CASE (cases of a wholesale product). */
    public record StockLine(UUID productId, int quantity, String unit) {
        public StockLine {
            unit = unit == null || unit.isBlank() ? "UNIT" : unit;
        }

        public StockLine(UUID productId, int quantity) {
            this(productId, quantity, "UNIT");
        }

        public boolean forCases() {
            return "CASE".equals(unit);
        }
    }
    public record StockReservationRequested(UUID saleId, UUID branchId, List<StockLine> lines) { }
    public record StockCommitRequested(UUID saleId) { }
    public record StockReleaseRequested(UUID saleId) { }
    public record StockReturnRequested(UUID saleId, UUID branchId, UUID refundId, List<StockLine> lines) { }

    // ---- inventory.events ----
    public record Shortage(UUID productId, int requested, int available, String unit) {
        public Shortage {
            unit = unit == null || unit.isBlank() ? "UNIT" : unit;
        }

        public Shortage(UUID productId, int requested, int available) {
            this(productId, requested, available, "UNIT");
        }
    }
    public record StockReserved(UUID saleId, UUID reservationId) { }
    public record StockReservationFailed(UUID saleId, List<Shortage> shortages) { }
    /** unitCost = average cost at the moment of sale, so Sales/Reporting can compute COGS. */
    public record CostedLine(UUID productId, int quantity, BigDecimal unitCost, String unit) {
        public CostedLine {
            unit = unit == null || unit.isBlank() ? "UNIT" : unit;
        }

        public CostedLine(UUID productId, int quantity, BigDecimal unitCost) {
            this(productId, quantity, unitCost, "UNIT");
        }
    }
    public record StockCommitted(UUID saleId, List<CostedLine> lines) { }
    public record StockCommitFailed(UUID saleId, String reason) { }
    public record StockReleased(UUID saleId) { }
    public record StockReservationExpired(UUID saleId) { }
    public record StockReturned(UUID saleId, UUID refundId) { }
    public record LowStockDetected(UUID productId, String sku, String productName, int quantityOnHand,
                                   int minStockLevel, UUID branchId) {
        public LowStockDetected(UUID productId, String sku, String productName, int quantityOnHand, int minStockLevel) {
            this(productId, sku, productName, quantityOnHand, minStockLevel, null);
        }
    }
    public record StockMovementRecorded(UUID movementId, UUID productId, String sku, String type, int quantityDelta,
                                        BigDecimal unitCost, int balanceAfter, Instant occurredAt,
                                        UUID branchId) { }

    /**
     * Wholesale cases were converted into single retail units in one branch. Internal transfer only: no sale, no purchase,
     * no revenue and no new physical stock. Published on inventory.events (type inventory.stock.converted).
     */
    public record StockConverted(UUID conversionId, String number, UUID branchId, UUID productId, String sku,
                                 String productName, int casesConverted, int unitsPerCase, int retailUnitsAdded,
                                 int wholesaleBefore, int wholesaleAfter, int retailBefore, int retailAfter,
                                 BigDecimal unitCost, String performedBy, Instant occurredAt) { }

    /** One line of the audit trail (audit.events, type audit.recorded). details is a short human readable text. */
    public record AuditRecorded(String service, String action, String entityType, String entityId, String performedBy,
                                UUID branchId, String details, Instant occurredAt) { }

    /** A stock transfer between branches changed state (REQUESTED, APPROVED, RECEIVED, REJECTED, CANCELLED). */
    public record StockTransferStatusChanged(UUID transferId, String number, UUID fromBranchId, UUID toBranchId,
                                             String status) { }

    // ---- customer.events ----
    public record CustomerSnapshot(UUID customerId, String customerNumber, String displayName, String email,
                                   String phone, boolean active, String priceLevel) {
        public CustomerSnapshot(UUID customerId, String customerNumber, String displayName, String email,
                                String phone, boolean active) {
            this(customerId, customerNumber, displayName, email, phone, active, "RETAIL");
        }
    }

    // ---- sales.events (business events) ----
    /** Stock is held; payment-service uses this to know what to charge. */
    public record SaleAwaitingPayment(UUID saleId, String saleNumber, UUID customerId, BigDecimal total, UUID branchId) { }
    /** unit is UNIT or CASE: quantity, unitPrice and unitCost are all per that unit. */
    public record SaleCompletedLine(UUID productId, String sku, String name, int quantity, BigDecimal unitPrice,
                                    BigDecimal unitCost, String unit) {
        public SaleCompletedLine {
            unit = unit == null || unit.isBlank() ? "UNIT" : unit;
        }

        public SaleCompletedLine(UUID productId, String sku, String name, int quantity, BigDecimal unitPrice,
                                 BigDecimal unitCost) {
            this(productId, sku, name, quantity, unitPrice, unitCost, "UNIT");
        }
    }
    public record SaleCompleted(UUID saleId, String saleNumber, UUID customerId, BigDecimal subtotal,
                                BigDecimal discountAmount, BigDecimal taxAmount, BigDecimal total, String cashierId,
                                Instant completedAt, List<SaleCompletedLine> lines, UUID branchId) {
        public SaleCompleted(UUID saleId, String saleNumber, UUID customerId, BigDecimal subtotal,
                             BigDecimal discountAmount, BigDecimal taxAmount, BigDecimal total, String cashierId,
                             Instant completedAt, List<SaleCompletedLine> lines) {
            this(saleId, saleNumber, customerId, subtotal, discountAmount, taxAmount, total, cashierId, completedAt,
                    lines, null);
        }
    }
    public record SaleCancelled(UUID saleId, String saleNumber, String reason, Instant cancelledAt, UUID branchId) { }

    // ---- payment.events -> sales ----
    public record PaymentCompleted(UUID saleId, UUID paymentId, String method, BigDecimal amount) { }
    /** A check was accepted but has not cleared yet. */
    public record PaymentAwaitingClearance(UUID saleId, UUID paymentId, String method, BigDecimal amount) { }

    // ---- payment.events ----
    /** Every state change of a payment (reporting and audit). method: CASH, CHECK, CREDIT_CARD, DEBIT_CARD. */
    public record PaymentStatusChanged(UUID paymentId, UUID saleId, String method, String status, BigDecimal amount,
                                       Instant occurredAt, UUID branchId) {
        public PaymentStatusChanged(UUID paymentId, UUID saleId, String method, String status, BigDecimal amount,
                                    Instant occurredAt) {
            this(paymentId, saleId, method, status, amount, occurredAt, null);
        }
    }
    public record RefundCompleted(UUID saleId, UUID returnId, BigDecimal amount) { }
    public record RefundFailed(UUID saleId, UUID returnId, String reason) { }

    // ---- sales.events -> payment-service ----
    /** onCredit: the sale was charged to the customer's credit line, so credit-service (not payment-service) settles it. */
    public record RefundRequested(UUID saleId, UUID returnId, BigDecimal amount, String reason, boolean onCredit,
                                  UUID branchId) { }

    // ---- sales.events: goods returned (reporting uses it to correct revenue and cost of goods sold) ----
    /** revenueExTax = the part of the refund that is revenue (without tax); lines carry the cost at sale time. */
    public record SaleReturned(UUID saleId, String saleNumber, UUID returnId, BigDecimal amount,
                               BigDecimal revenueExTax, Instant occurredAt, List<SaleCompletedLine> lines,
                               UUID branchId) {
        public SaleReturned(UUID saleId, String saleNumber, UUID returnId, BigDecimal amount,
                            BigDecimal revenueExTax, Instant occurredAt, List<SaleCompletedLine> lines) {
            this(saleId, saleNumber, returnId, amount, revenueExTax, occurredAt, lines, null);
        }
    }

    // ---- report.events: a generated report is ready; notification-service emails it ----
    public record ReportRecipient(String userId, String name, String email, String language) { }
    public record ReportFileInfo(String format, String filename, long sizeBytes) { }
    /** Files are fetched by notification-service from reporting-service: GET /internal/reports/{id}/files/{format}. */
    public record ReportReady(UUID reportId, String type, String periodStart, String periodEnd, String title,
                              String language, List<ReportRecipient> recipients, List<ReportFileInfo> files,
                              java.util.Map<String, String> highlights) { }

    // ---- credit.events (credit-service) ----
    /** State of an account after the change; used by credit.account.* , credit.limit.updated, credit.balance.updated. */
    public record CreditAccountEvent(UUID accountId, String accountNumber, UUID customerId, String customerName,
                                     BigDecimal creditLimit, BigDecimal outstanding, BigDecimal available,
                                     String status, String reason, Instant occurredAt) { }
    /** credit.purchase.approved / credit.purchase.rejected (rejected: amount did not fit, reason says why). */
    public record CreditPurchaseEvent(UUID purchaseId, UUID saleId, String saleNumber, UUID accountId,
                                      UUID customerId, String customerName, BigDecimal amount,
                                      BigDecimal outstanding, BigDecimal available, java.time.LocalDate dueDate,
                                      String reason, Instant occurredAt, UUID branchId) { }
    /** credit.payment.received (status SUCCEEDED) and credit.payment.failed (status FAILED). */
    public record CreditPaymentEvent(UUID paymentId, String reference, UUID accountId, UUID customerId,
                                     String customerName, BigDecimal amount, String method, String status,
                                     BigDecimal outstanding, BigDecimal available, String failureReason,
                                     Instant occurredAt, UUID branchId) { }
    /** level is 80 or 100 (percent of the limit in use). */
    public record CreditLimitAlert(UUID accountId, String accountNumber, UUID customerId, String customerName,
                                   int level, BigDecimal creditLimit, BigDecimal outstanding, BigDecimal available,
                                   Instant occurredAt) { }
    public record CreditPaymentReminder(UUID accountId, UUID customerId, String customerName, UUID purchaseId,
                                        String saleNumber, BigDecimal remaining, java.time.LocalDate dueDate,
                                        boolean overdue, Instant occurredAt) { }

    // ---- branch.events (branch-service) ----
    /** branch.created / branch.updated: full state, so consumers keep a local copy of the name and currency. */
    public record BranchEvent(UUID branchId, String code, String name, String currency, boolean main, boolean active,
                              Instant occurredAt) { }
    /** business.settings.updated: mode is RETAIL, WHOLESALE or MIXED. */
    public record BusinessSettingsEvent(String name, String mode, boolean multiBranch, String defaultCurrency,
                                        Instant occurredAt) { }

    /** supplier.upserted / supplier.deleted: full state, so product-service keeps a local copy for its supplier link. */
    public record SupplierEvent(UUID supplierId, String name, String contactName, String email, String phone,
                                String address, boolean active, Instant occurredAt) { }

    /**
     * Goods arrived in a branch against a purchase order. unitCost is in the BRANCH currency (already converted), so
     * inventory-service can value the stock without knowing about exchange rates.
     */
    public record GoodsReceived(UUID receiptId, String receiptNumber, UUID purchaseOrderId, String poNumber,
                                UUID supplierId, UUID branchId, String currency, String receivedBy, Instant receivedAt,
                                List<GoodsReceivedLine> lines) { }

    public record GoodsReceivedLine(UUID productId, int quantity, BigDecimal unitCost) { }

    /** Every purchase order status change (accounts payable and reports build on this). total is in the order currency. */
    public record PurchaseOrderStatusChanged(UUID purchaseOrderId, String number, UUID branchId, UUID supplierId,
                                             String status, String currency, BigDecimal total, Instant occurredAt) { }

    /** A supplier bill (accounts payable) was posted, paid or voided. Amounts are in the bill currency. */
    public record SupplierBillStatusChanged(UUID billId, String number, UUID branchId, UUID supplierId, String status,
                                            String currency, BigDecimal total, BigDecimal amountPaid,
                                            java.time.LocalDate dueDate, Instant occurredAt) { }

    /** Money paid to a supplier (type supplier_payment.recorded) or taken back (supplier_payment.voided). */
    public record SupplierPaymentEvent(UUID paymentId, String number, UUID billId, String billNumber, UUID branchId,
                                       UUID supplierId, String currency, BigDecimal amount, String method,
                                       Instant occurredAt) { }

    /** A cash register shift was opened (type register.shift_opened) or closed (register.shift_closed). */
    public record RegisterShiftEvent(UUID shiftId, String number, UUID registerId, String registerName, UUID branchId,
                                     String openedByName, String closedByName, BigDecimal openingFloat,
                                     BigDecimal expectedCash, BigDecimal countedCash, BigDecimal variance,
                                     boolean reviewRequired, Instant occurredAt) { }
}
