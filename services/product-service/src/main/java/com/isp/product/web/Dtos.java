package com.isp.product.web;

import com.isp.product.domain.Category;
import com.isp.product.domain.Product;
import com.isp.product.domain.ProductStatus;
import com.isp.product.domain.ProductType;
import com.isp.product.domain.Supplier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    // ---------- products ----------
    public record ProductDto(UUID id, String sku, String barcode, String name, String description,
                             UUID categoryId, String categoryName, UUID supplierId, String supplierName,
                             BigDecimal purchasePrice, BigDecimal sellingPrice, String imageUrl,
                             ProductStatus status, Instant createdAt, Instant updatedAt,
                             /** Branch price override of the working branch (null = none or All branches). */
                             BigDecimal branchPrice,
                             /** Price this branch charges: branch price when set, else the business-wide price. */
                             BigDecimal effectivePrice,
                             /** True when the product is available in the working branch. */
                             boolean inBranch,
                             BigDecimal wholesalePrice, List<PriceTierDto> priceTiers,
                             ProductType productType, Integer unitsPerCase, BigDecimal casePrice, BigDecimal caseCost) {
        public static ProductDto from(Product p) {
            return from(p, null, false);
        }

        public static ProductDto from(Product p, BigDecimal branchPrice, boolean inBranch) {
            Supplier s = p.getSupplier();
            return new ProductDto(p.getId(), p.getSku(), p.getBarcode(), p.getName(), p.getDescription(),
                    p.getCategory().getId(), p.getCategory().getName(),
                    s == null ? null : s.getId(), s == null ? null : s.getName(),
                    p.getPurchasePrice(), p.getSellingPrice(), p.getImageUrl(), p.getStatus(),
                    p.getCreatedAt(), p.getUpdatedAt(), branchPrice,
                    branchPrice != null ? branchPrice : p.getSellingPrice(), inBranch, p.getWholesalePrice(),
                    p.getPriceTiers().stream().map(t -> new PriceTierDto(t.getMinQuantity(), t.getUnitPrice())).toList(),
                    p.getProductType() == null ? ProductType.RETAIL : p.getProductType(), p.getUnitsPerCase(),
                    p.getCasePrice(), p.getCaseCost());
        }
    }

    public record PriceTierDto(@Min(2) int minQuantity,
                               @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice) { }

    public record BranchAssignmentDto(UUID productId, UUID branchId, BigDecimal priceOverride, boolean active) {
        public static BranchAssignmentDto from(com.isp.product.domain.ProductBranch b) {
            return new BranchAssignmentDto(b.getProductId(), b.getBranchId(), b.getPriceOverride(), b.isActive());
        }
    }

    /** priceOverride null = use the business-wide selling price in that branch. */
    public record AssignBranchRequest(@DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal priceOverride) { }

    /**
     * productType null = RETAIL. RETAIL needs purchasePrice and sellingPrice (per unit). WHOLESALE needs unitsPerCase (2 or more),
     * casePrice and caseCost (per case); purchasePrice and sellingPrice are then per single unit and default to
     * caseCost / unitsPerCase and casePrice / unitsPerCase when left empty.
     */
    public record CreateProductRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{1,39}$") String sku,
            @Size(min = 4, max = 48) @Pattern(regexp = "^[A-Za-z0-9-]+$") String barcode,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 2000) String description,
            @NotNull UUID categoryId,
            UUID supplierId,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal purchasePrice,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal sellingPrice,
            @Size(max = 500) String imageUrl,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal wholesalePrice,
            @Size(max = 20) List<@Valid PriceTierDto> priceTiers,
            ProductType productType,
            @Min(2) @jakarta.validation.constraints.Max(100000) Integer unitsPerCase,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal casePrice,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal caseCost) {
        public CreateProductRequest(String sku, String barcode, String name, String description, UUID categoryId,
                                    UUID supplierId, BigDecimal purchasePrice, BigDecimal sellingPrice, String imageUrl) {
            this(sku, barcode, name, description, categoryId, supplierId, purchasePrice, sellingPrice, imageUrl, null,
                    null, null, null, null, null);
        }

        public CreateProductRequest(String sku, String barcode, String name, String description, UUID categoryId,
                                    UUID supplierId, BigDecimal purchasePrice, BigDecimal sellingPrice, String imageUrl,
                                    BigDecimal wholesalePrice, List<PriceTierDto> priceTiers) {
            this(sku, barcode, name, description, categoryId, supplierId, purchasePrice, sellingPrice, imageUrl,
                    wholesalePrice, priceTiers, null, null, null, null);
        }
    }

    /** SKU and product type are immutable after creation (other services and stock rows depend on them). */
    public record UpdateProductRequest(
            @Size(min = 4, max = 48) @Pattern(regexp = "^[A-Za-z0-9-]+$") String barcode,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 2000) String description,
            @NotNull UUID categoryId,
            UUID supplierId,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal purchasePrice,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal sellingPrice,
            @Size(max = 500) String imageUrl,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal wholesalePrice,
            @Size(max = 20) List<@Valid PriceTierDto> priceTiers,
            @Min(2) @jakarta.validation.constraints.Max(100000) Integer unitsPerCase,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal casePrice,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal caseCost) {
        public UpdateProductRequest(String barcode, String name, String description, UUID categoryId, UUID supplierId,
                                    BigDecimal purchasePrice, BigDecimal sellingPrice, String imageUrl) {
            this(barcode, name, description, categoryId, supplierId, purchasePrice, sellingPrice, imageUrl, null, null,
                    null, null, null);
        }

        public UpdateProductRequest(String barcode, String name, String description, UUID categoryId, UUID supplierId,
                                    BigDecimal purchasePrice, BigDecimal sellingPrice, String imageUrl,
                                    BigDecimal wholesalePrice, List<PriceTierDto> priceTiers) {
            this(barcode, name, description, categoryId, supplierId, purchasePrice, sellingPrice, imageUrl,
                    wholesalePrice, priceTiers, null, null, null);
        }
    }

    public record StatusRequest(@NotNull ProductStatus status) { }

    // ---------- categories ----------
    public record CategoryDto(UUID id, String name, String description, UUID parentId, boolean active) {
        public static CategoryDto from(Category c) {
            return new CategoryDto(c.getId(), c.getName(), c.getDescription(),
                    c.getParent() == null ? null : c.getParent().getId(), c.isActive());
        }
    }

    public record CategoryNode(UUID id, String name, String description, boolean active, List<CategoryNode> children) { }

    public record CategoryRequest(@NotBlank @Size(max = 120) String name, @Size(max = 500) String description,
                                  UUID parentId, Boolean active) { }

    // ---------- suppliers ----------
    public record SupplierDto(UUID id, String name, String contactName, String email, String phone, String address,
                              boolean active) {
        public static SupplierDto from(Supplier s) {
            return new SupplierDto(s.getId(), s.getName(), s.getContactName(), s.getEmail(), s.getPhone(),
                    s.getAddress(), s.isActive());
        }
    }

    public record SupplierRequest(@NotBlank @Size(max = 150) String name, @Size(max = 120) String contactName,
                                  @Email @Size(max = 254) String email, @Size(max = 30) String phone,
                                  @Size(max = 300) String address, Boolean active) { }
}
