package com.isp.product.service;

import com.isp.common.security.BranchScope;
import com.isp.common.web.BusinessException;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.audit.AuditEvent;
import com.isp.product.audit.Auditor;
import com.isp.messaging.events.Contracts.ProductBranchAssigned;
import com.isp.messaging.events.Contracts.ProductBranchUnassigned;
import com.isp.messaging.events.Contracts.ProductSnapshot;
import com.isp.product.domain.Category;
import com.isp.product.domain.Product;
import com.isp.product.domain.ProductBranch;
import com.isp.product.domain.ProductBranchId;
import com.isp.product.domain.ProductStatus;
import com.isp.product.domain.ProductType;
import com.isp.product.domain.Supplier;
import com.isp.product.repo.CategoryRepository;
import com.isp.product.repo.ProductBranchRepository;
import com.isp.product.repo.ProductRepository;
import com.isp.product.repo.ProductSpecs;
import com.isp.product.repo.SupplierRepository;
import com.isp.product.web.Dtos.BranchAssignmentDto;
import com.isp.product.web.Dtos.CreateProductRequest;
import com.isp.product.web.Dtos.ProductDto;
import com.isp.product.web.Dtos.UpdateProductRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.UUID;

/** Every state change also writes an outbox event (ProductCreated/Updated/Deleted) in the same transaction. */
@Service
public class ProductService {

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final SupplierRepository suppliers;
    private final ProductBranchRepository branches;
    private final BranchClient branchClient;
    private final OutboxService outbox;
    private final Auditor auditor;

    public ProductService(ProductRepository products, CategoryRepository categories, SupplierRepository suppliers,
                          ProductBranchRepository branches, BranchClient branchClient, OutboxService outbox,
                          Auditor auditor) {
        this.branches = branches;
        this.branchClient = branchClient;
        this.products = products;
        this.categories = categories;
        this.suppliers = suppliers;
        this.outbox = outbox;
        this.auditor = auditor;
    }

    /** Products available in the working branch; head office in "All branches" mode sees the whole catalogue. */
    @Transactional(readOnly = true)
    public Page<ProductDto> search(BranchScope scope, String q, UUID categoryId, UUID supplierId, ProductStatus status,
                                   Pageable pageable) {
        UUID branchId = scope.filter();
        Page<Product> page = products.findAll(ProductSpecs.filter(q, categoryId, supplierId, status, branchId), pageable);
        return toDtos(page, branchId);
    }

    /** The whole business catalogue, so a branch manager can find a product to make available in the branch. */
    @Transactional(readOnly = true)
    public Page<ProductDto> catalog(BranchScope scope, String q, Pageable pageable) {
        Page<Product> page = products.findAll(ProductSpecs.filter(q, null, null, null, null), pageable);
        return toDtos(page, scope.filter());
    }

    @Transactional(readOnly = true)
    public ProductDto get(BranchScope scope, UUID id) {
        Product p = find(scope, id);
        return toDto(p, scope.filter());
    }

    /** POS lookup: exact SKU or barcode match, among the products of the working branch. */
    @Transactional(readOnly = true)
    public ProductDto byCode(BranchScope scope, String code) {
        String c = code.trim();
        Product p = products.findBySkuAndDeletedAtIsNull(c.toUpperCase(Locale.ROOT))
                .or(() -> products.findByBarcodeAndDeletedAtIsNull(c))
                .filter(x -> scope.filter() == null
                        || branches.existsByProductIdAndBranchIdAndActiveTrue(x.getId(), scope.filter()))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
        return toDto(p, scope.filter());
    }

    /** The new product is made available in the working branch (head office must have chosen one). */
    @Transactional
    public ProductDto create(BranchScope scope, CreateProductRequest r) {
        UUID branchId = scope.require();
        String sku = r.sku().trim().toUpperCase(Locale.ROOT);
        String barcode = blankToNull(r.barcode());
        if (products.existsBySku(sku)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.sku");
        }
        if (barcode != null && products.existsByBarcode(barcode)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.barcode");
        }
        Product p = new Product();
        p.setSku(sku);
        p.setProductType(r.productType() == null ? ProductType.RETAIL : r.productType());
        applyType(p, r.unitsPerCase(), r.casePrice(), r.caseCost(), r.purchasePrice(), r.sellingPrice());
        apply(p, barcode, r.name(), r.description(), r.categoryId(), r.supplierId(), p.getPurchasePrice(),
                p.getSellingPrice(), r.imageUrl());
        applyWholesale(p, r.wholesalePrice(), r.priceTiers());
        products.saveAndFlush(p);
        publish(EventTypes.PRODUCT_CREATED, p);
        ProductBranch pb = branches.saveAndFlush(new ProductBranch(p.getId(), branchId));
        publishAssigned(p, pb);
        audit("CREATE", p, "Product " + p.getSku() + " created", null, null, snap(p), branchId, null);
        return ProductDto.from(p, null, true);
    }

    @Transactional
    public ProductDto update(BranchScope scope, UUID id, UpdateProductRequest r) {
        Product p = find(scope, id);
        Map<String, Object> before = snap(p);
        String barcode = blankToNull(r.barcode());
        if (barcode != null && !barcode.equals(p.getBarcode()) && products.existsByBarcode(barcode)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.barcode");
        }
        applyType(p, r.unitsPerCase(), r.casePrice(), r.caseCost(), r.purchasePrice(), r.sellingPrice());
        apply(p, barcode, r.name(), r.description(), r.categoryId(), r.supplierId(), p.getPurchasePrice(),
                p.getSellingPrice(), r.imageUrl());
        applyWholesale(p, r.wholesalePrice(), r.priceTiers());
        products.saveAndFlush(p);
        publish(EventTypes.PRODUCT_UPDATED, p);
        Map<String, Object> after = snap(p);
        audit("UPDATE", p, "Product " + p.getSku() + " changed", null, before, after, scope.filter(), null);
        if (pricesDiffer(before, after)) {
            audit("PRICE_CHANGED", p, "Price of " + p.getSku() + " changed", null, priceOnly(before), priceOnly(after),
                    scope.filter(), AuditEvent.FINANCIAL);
        }
        return toDto(p, scope.filter());
    }

    @Transactional
    public ProductDto setStatus(BranchScope scope, UUID id, ProductStatus status) {
        Product p = find(scope, id);
        ProductStatus was = p.getStatus();
        p.setStatus(status);
        products.saveAndFlush(p);
        publish(EventTypes.PRODUCT_UPDATED, p);
        audit("STATUS_CHANGED", p, "Product " + p.getSku() + " is now " + status, null,
                Auditor.map("status", String.valueOf(was)), Auditor.map("status", status.name()), scope.filter(), null);
        return toDto(p, scope.filter());
    }

    /**
     * Soft delete: keeps history and the SKU reserved; downstream services deactivate their copy.
     * The product is shared by every branch, so only head office may delete it; a branch removes it from itself.
     */
    @Transactional
    public void delete(BranchScope scope, UUID id) {
        if (!scope.headOffice()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.product_shared");
        }
        Product p = find(scope, id);
        p.setStatus(ProductStatus.INACTIVE);
        p.setDeletedAt(Instant.now());
        products.saveAndFlush(p);
        publish(EventTypes.PRODUCT_DELETED, p);
        audit("DELETE", p, "Product " + p.getSku() + " deleted (kept in history)", null, snap(p), null, scope.filter(), null);
    }

    // ------------------------------------------------------------ branch assignment
    @Transactional(readOnly = true)
    public List<BranchAssignmentDto> assignments(UUID productId) {
        find(new BranchScope(null, true), productId);
        return branches.findByProductIdOrderByBranchId(productId).stream().map(BranchAssignmentDto::from).toList();
    }

    /** Makes the product available in a branch (or changes its branch price). priceOverride null = business price. */
    @Transactional
    public BranchAssignmentDto assign(BranchScope scope, UUID productId, UUID branchId, BigDecimal priceOverride) {
        requireBranchAccess(scope, branchId);
        Product p = products.findById(productId).filter(x -> x.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
        if (priceOverride != null && priceOverride.signum() < 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.price_override_invalid");
        }
        branchClient.requireActive(branchId);
        ProductBranch pb = branches.findById(new ProductBranchId(productId, branchId))
                .orElseGet(() -> new ProductBranch(productId, branchId));
        pb.setActive(true);
        pb.setPriceOverride(priceOverride);
        branches.saveAndFlush(pb);
        publishAssigned(p, pb);
        audit("BRANCH_ASSIGNED", p, "Product " + p.getSku() + " made available in a branch", null, null,
                Auditor.map("branchId", branchId, "priceOverride", priceOverride), branchId,
                priceOverride == null ? null : AuditEvent.FINANCIAL);
        return BranchAssignmentDto.from(pb);
    }

    /** Removes the product from a branch. Its stock record stays (history) but the product is no longer sellable there. */
    @Transactional
    public void unassign(BranchScope scope, UUID productId, UUID branchId) {
        requireBranchAccess(scope, branchId);
        ProductBranch pb = branches.findById(new ProductBranchId(productId, branchId))
                .filter(ProductBranch::isActive)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.product_not_in_branch"));
        pb.setActive(false);
        branches.saveAndFlush(pb);
        outbox.publish(EventTopics.PRODUCT, productId.toString(), EventTypes.PRODUCT_BRANCH_UNASSIGNED,
                new ProductBranchUnassigned(productId, branchId));
        products.findById(productId).ifPresent(prod -> audit("BRANCH_UNASSIGNED", prod,
                "Product " + prod.getSku() + " removed from a branch", null, Auditor.map("branchId", branchId), null,
                branchId, null));
    }

    /** Branch staff may only act on their own branch; head office on any. */
    private static void requireBranchAccess(BranchScope scope, UUID branchId) {
        if (!scope.headOffice() && !branchId.equals(scope.filter())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.branch_not_allowed");
        }
    }

    private ProductDto toDto(Product p, UUID branchId) {
        if (branchId == null) {
            return ProductDto.from(p);
        }
        ProductBranch pb = branches.findById(new ProductBranchId(p.getId(), branchId)).filter(ProductBranch::isActive)
                .orElse(null);
        return ProductDto.from(p, pb == null ? null : pb.getPriceOverride(), pb != null);
    }

    private Page<ProductDto> toDtos(Page<Product> page, UUID branchId) {
        if (branchId == null || page.isEmpty()) {
            return page.map(ProductDto::from);
        }
        Map<UUID, ProductBranch> mine = branches.findByBranchIdAndActiveTrueAndProductIdIn(branchId,
                        page.getContent().stream().map(Product::getId).toList()).stream()
                .collect(Collectors.toMap(ProductBranch::getProductId, Function.identity()));
        return page.map(p -> {
            ProductBranch pb = mine.get(p.getId());
            return ProductDto.from(p, pb == null ? null : pb.getPriceOverride(), pb != null);
        });
    }

    /** A product of the working branch (or any product in "All branches" mode). */
    private Product find(BranchScope scope, UUID id) {
        Product p = products.findById(id).filter(x -> x.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
        if (scope.filter() != null && !branches.existsByProductIdAndBranchIdAndActiveTrue(id, scope.filter())) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.product_not_in_branch");
        }
        return p;
    }

    private void apply(Product p, String barcode, String name, String description, UUID categoryId, UUID supplierId,
                       BigDecimal purchase, BigDecimal selling, String imageUrl) {
        Category category = categories.findById(categoryId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
        if (!category.isActive()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.category_inactive");
        }
        Supplier supplier = null;
        if (supplierId != null) {
            supplier = suppliers.findById(supplierId)
                    .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
        }
        p.setBarcode(barcode);
        p.setName(name.trim());
        p.setDescription(description);
        p.setCategory(category);
        p.setSupplier(supplier);
        p.setPurchasePrice(purchase);
        p.setSellingPrice(selling);
        p.setImageUrl(blankToNull(imageUrl));
    }

    /**
     * Type rules. RETAIL: per-unit selling price and cost are required and the case fields are cleared.
     * WHOLESALE: units per case (2 or more), price per case and cost per case are required; the per-unit cost and
     * selling price (used once cases are converted to retail units) default to the case value divided by the units.
     */
    private void applyType(Product p, Integer unitsPerCase, BigDecimal casePrice, BigDecimal caseCost,
                           BigDecimal purchase, BigDecimal selling) {
        if (p.getProductType() == ProductType.WHOLESALE) {
            if (unitsPerCase == null || unitsPerCase < 2) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.units_per_case_invalid");
            }
            if (casePrice == null || caseCost == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.case_prices_required");
            }
            BigDecimal units = BigDecimal.valueOf(unitsPerCase);
            p.setUnitsPerCase(unitsPerCase);
            p.setCasePrice(casePrice);
            p.setCaseCost(caseCost);
            p.setPurchasePrice(purchase != null ? purchase : caseCost.divide(units, 2, java.math.RoundingMode.HALF_UP));
            p.setSellingPrice(selling != null ? selling : casePrice.divide(units, 2, java.math.RoundingMode.HALF_UP));
        } else {
            if (purchase == null || selling == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.retail_prices_required");
            }
            p.setUnitsPerCase(null);
            p.setCasePrice(null);
            p.setCaseCost(null);
            p.setPurchasePrice(purchase);
            p.setSellingPrice(selling);
        }
    }

    /**
     * Wholesale price (optional) and quantity breaks. A break starts at 2 units or more, each quantity appears once,
     * and a bigger quantity never costs more per unit than a smaller one.
     */
    private void applyWholesale(Product p, BigDecimal wholesale, java.util.List<com.isp.product.web.Dtos.PriceTierDto> tiers) {
        p.setWholesalePrice(wholesale);
        java.util.List<com.isp.product.domain.PriceTier> sorted = (tiers == null ? java.util.List.<com.isp.product.web.Dtos.PriceTierDto>of() : tiers)
                .stream().sorted(java.util.Comparator.comparingInt(com.isp.product.web.Dtos.PriceTierDto::minQuantity))
                .map(t -> new com.isp.product.domain.PriceTier(t.minQuantity(), t.unitPrice())).toList();
        for (int i = 0; i < sorted.size(); i++) {
            if (i > 0 && sorted.get(i).getMinQuantity() == sorted.get(i - 1).getMinQuantity()) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.tier_duplicate");
            }
            if (i > 0 && sorted.get(i).getUnitPrice().compareTo(sorted.get(i - 1).getUnitPrice()) > 0) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.tier_not_decreasing");
            }
        }
        p.getPriceTiers().clear();
        p.getPriceTiers().addAll(sorted);
    }

    /** The fields worth comparing in an audit line (no picture data). */
    private static Map<String, Object> snap(Product p) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("name", p.getName());
        m.put("barcode", p.getBarcode());
        m.put("type", p.getProductType() == null ? null : p.getProductType().name());
        m.put("categoryId", p.getCategory() == null ? null : p.getCategory().getId());
        m.put("supplierId", p.getSupplier() == null ? null : p.getSupplier().getId());
        m.put("purchasePrice", p.getPurchasePrice());
        m.put("sellingPrice", p.getSellingPrice());
        m.put("wholesalePrice", p.getWholesalePrice());
        m.put("unitsPerCase", p.getUnitsPerCase());
        m.put("casePrice", p.getCasePrice());
        m.put("caseCost", p.getCaseCost());
        m.put("priceTiers", p.getPriceTiers().stream().map(t -> t.getMinQuantity() + "+=" + t.getUnitPrice()).toList());
        m.put("status", p.getStatus() == null ? null : p.getStatus().name());
        return m;
    }

    private static final java.util.List<String> PRICE_KEYS = java.util.List.of("purchasePrice", "sellingPrice",
            "wholesalePrice", "casePrice", "caseCost", "priceTiers");

    private static boolean pricesDiffer(Map<String, Object> a, Map<String, Object> b) {
        return PRICE_KEYS.stream().anyMatch(k -> !String.valueOf(a.get(k)).equals(String.valueOf(b.get(k))));
    }

    private static Map<String, Object> priceOnly(Map<String, Object> m) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        PRICE_KEYS.forEach(k -> out.put(k, m.get(k)));
        return out;
    }

    private void audit(String action, Product p, String summary, String reason, Map<String, Object> before,
                       Map<String, Object> after, UUID branch, String sensitivity) {
        AuditEvent.Builder b = auditor.line("PRODUCT", action).entity("PRODUCT", p.getId(), p.getSku())
                .outcome(AuditEvent.SUCCESS).summary(summary).reason(reason).before(before).after(after);
        if (branch != null) {
            b.branch(branch);
        }
        if (sensitivity != null) {
            b.sensitivity(sensitivity);
        }
        auditor.save(b);
    }

    private void publishAssigned(Product p, ProductBranch pb) {
        outbox.publish(EventTopics.PRODUCT, p.getId().toString(), EventTypes.PRODUCT_BRANCH_ASSIGNED,
                new ProductBranchAssigned(p.getId(), pb.getBranchId(), pb.getPriceOverride(), snapshot(p)));
    }

    private void publish(String type, Product p) {
        outbox.publish(EventTopics.PRODUCT, p.getId().toString(), type, snapshot(p));
    }

    /** Re-sends every live product (with its picture) so the other services refresh their copy. */
    @Transactional
    public int republishAll() {
        List<Product> all = products.findAll().stream().filter(p -> p.getDeletedAt() == null).toList();
        all.forEach(p -> publish(EventTypes.PRODUCT_UPDATED, p));
        return all.size();
    }

    private static ProductSnapshot snapshot(Product p) {
        return new ProductSnapshot(p.getId(), p.getSku(), p.getBarcode(), p.getName(),
                p.getCategory().getId(), p.getCategory().getName(),
                p.getSupplier() == null ? null : p.getSupplier().getId(),
                p.getPurchasePrice(), p.getSellingPrice(),
                p.getStatus() == ProductStatus.ACTIVE && p.getDeletedAt() == null, p.getWholesalePrice(),
                p.getPriceTiers().stream().map(t -> new com.isp.messaging.events.Contracts.PriceTier(t.getMinQuantity(),
                        t.getUnitPrice())).toList(),
                (p.getProductType() == null ? ProductType.RETAIL : p.getProductType()).name(), p.getUnitsPerCase(),
                p.getCasePrice(), p.getCaseCost(), p.getImageUrl());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
