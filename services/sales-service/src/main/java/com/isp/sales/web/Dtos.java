package com.isp.sales.web;

import com.isp.sales.domain.ProductInfo;
import com.isp.sales.domain.Sale;
import com.isp.sales.domain.ReturnLine;
import com.isp.sales.domain.SaleLine;
import com.isp.sales.domain.SaleReturn;
import com.isp.sales.domain.ReturnStatus;
import com.isp.sales.domain.SaleStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    /** unit: UNIT (default) or CASE (wholesale products only, sold at the case price). */
    public record ItemRequest(@NotNull UUID productId, @Min(1) @Max(100000) int quantity,
                              @Pattern(regexp = "UNIT|CASE") String unit) {
        public ItemRequest(UUID productId, int quantity) {
            this(productId, quantity, "UNIT");
        }

        public boolean forCases() {
            return "CASE".equals(unit);
        }
    }

    public record CreateSaleRequest(UUID customerId,
                                    @NotEmpty @Size(max = 200) List<@Valid ItemRequest> items,
                                    @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal discountAmount,
                                    @Size(max = 500) String notes) { }

    public record CancelRequest(@NotBlank @Size(max = 300) String reason) { }

    public record DevPaymentRequest(@NotBlank String outcome) { }

    public record SaleLineDto(int lineNo, UUID productId, String sku, String productName, int quantity,
                              BigDecimal unitPrice, BigDecimal lineTotal, int returnedQuantity, String unit,
                              Integer unitsPerCase) {
        static SaleLineDto from(SaleLine l) {
            return new SaleLineDto(l.getLineNo(), l.getProductId(), l.getSku(), l.getProductName(), l.getQuantity(),
                    l.getUnitPrice(), l.getLineTotal(), l.getReturnedQuantity(), l.getUnit(), l.getUnitsPerCase());
        }
    }

    public record SaleDto(UUID id, String saleNumber, SaleStatus status, UUID customerId, String customerName,
                          BigDecimal subtotal, BigDecimal discountAmount, BigDecimal taxAmount, BigDecimal total,
                          BigDecimal refundedAmount, String notes, String cashierName, String failureReason, String cancelReason,
                          Instant createdAt, Instant completedAt, List<SaleLineDto> lines, boolean onCredit,
                          java.time.LocalDate creditDueDate) {
        public static SaleDto from(Sale s) {
            return new SaleDto(s.getId(), s.getSaleNumber(), s.getStatus(), s.getCustomerId(), s.getCustomerName(),
                    s.getSubtotal(), s.getDiscountAmount(), s.getTaxAmount(), s.getTotal(), s.getRefundedAmount(),
                    s.getNotes(), s.getCashierName(), s.getFailureReason(), s.getCancelReason(), s.getCreatedAt(),
                    s.getCompletedAt(), s.getLines().stream().map(SaleLineDto::from).toList(), s.isOnCredit(),
                    s.getCreditDueDate());
        }
    }

    public record SaleSummaryDto(UUID id, String saleNumber, SaleStatus status, String customerName, BigDecimal total,
                                 String cashierName, Instant createdAt, UUID branchId) {
        public static SaleSummaryDto from(Sale s) {
            return new SaleSummaryDto(s.getId(), s.getSaleNumber(), s.getStatus(), s.getCustomerName(), s.getTotal(),
                    s.getCashierName(), s.getCreatedAt(), s.getBranchId());
        }
    }

    /** Everything the browser needs to print a receipt. */
    public record ReceiptDto(String storeName, String storeAddress, String storePhone, String saleNumber,
                             SaleStatus status, Instant date, String cashier, String customer,
                             List<SaleLineDto> lines, BigDecimal subtotal, BigDecimal discountAmount,
                             BigDecimal taxAmount, BigDecimal total, boolean onCredit,
                             java.time.LocalDate creditDueDate) {
        public static ReceiptDto from(Sale s, String store, String address, String phone) {
            return new ReceiptDto(store, address, phone, s.getSaleNumber(), s.getStatus(),
                    s.getCompletedAt() != null ? s.getCompletedAt() : s.getCreatedAt(), s.getCashierName(),
                    s.getCustomerName(), s.getLines().stream().map(SaleLineDto::from).toList(), s.getSubtotal(),
                    s.getDiscountAmount(), s.getTaxAmount(), s.getTotal(), s.isOnCredit(), s.getCreditDueDate());
        }
    }

    public record CatalogTierDto(int minQuantity, BigDecimal unitPrice) { }

    /** sellingPrice is the unit price at quantity 1 for this customer; tiers are the cheaper quantity breaks. */
    public record CatalogItemDto(UUID productId, String sku, String barcode, String name, BigDecimal sellingPrice,
                                 List<CatalogTierDto> tiers, String productType, Integer unitsPerCase,
                                 BigDecimal casePrice, String imageUrl) {
        public static CatalogItemDto from(ProductInfo p) {
            return from(p, null, false);
        }

        /** Price of the working branch: its override when set, else the business-wide price. */
        public static CatalogItemDto from(ProductInfo p, BigDecimal branchPrice, boolean wholesaleBuyer) {
            if (branchPrice != null) {   // the branch's own price list: no wholesale price, no quantity breaks
                return new CatalogItemDto(p.getProductId(), p.getSku(), p.getBarcode(), p.getName(), branchPrice,
                        List.of(), p.getProductType(), p.getUnitsPerCase(), p.soldByCase() ? p.getCasePrice() : null, p.getImageUrl());
            }
            BigDecimal base = p.getSellingPrice();
            return new CatalogItemDto(p.getProductId(), p.getSku(), p.getBarcode(), p.getName(),
                    com.isp.sales.service.PriceResolver.basePrice(base, p.getWholesalePrice(), wholesaleBuyer),
                    com.isp.sales.service.PriceResolver.usefulTiers(base, p.getWholesalePrice(), wholesaleBuyer,
                            p.getPriceTiers()).stream()
                            .map(t -> new CatalogTierDto(t.getMinQuantity(), t.getUnitPrice())).toList(),
                    p.getProductType(), p.getUnitsPerCase(), p.soldByCase() ? p.getCasePrice() : null, p.getImageUrl());
        }
    }

    public record ReturnRequest(@NotEmpty @Size(max = 200) List<@Valid ItemRequest> items,
                                @NotBlank @Size(max = 300) String reason) { }

    public record ReturnLineDto(UUID productId, int quantity, String unit) { }

    public record ReturnDto(UUID id, UUID saleId, BigDecimal amount, String reason, ReturnStatus status,
                            String failureReason, String createdByName, Instant createdAt,
                            List<ReturnLineDto> lines) {
        public static ReturnDto from(SaleReturn r) {
            return new ReturnDto(r.getId(), r.getSaleId(), r.getAmount(), r.getReason(), r.getStatus(),
                    r.getFailureReason(), r.getCreatedByName(), r.getCreatedAt(),
                    r.getLines().stream().map((ReturnLine l) -> new ReturnLineDto(l.getProductId(), l.getQuantity(), l.getUnit()))
                            .toList());
        }
    }
}
