package com.isp.sales.service;

import com.isp.common.web.BusinessException;
import com.isp.sales.audit.Auditor;
import com.isp.sales.domain.CustomerInfo;
import com.isp.sales.domain.ProductBranchInfo;
import com.isp.sales.domain.ProductInfo;
import com.isp.sales.domain.Sale;
import com.isp.sales.domain.SaleLine;
import com.isp.sales.domain.SaleStatus;
import com.isp.sales.repo.CustomerInfoRepository;
import com.isp.sales.repo.ProductBranchInfoRepository;
import com.isp.sales.repo.ProductInfoRepository;
import com.isp.sales.repo.SaleRepository;
import com.isp.sales.web.Dtos.CatalogItemDto;
import com.isp.sales.web.Dtos.CreateSaleRequest;
import com.isp.sales.web.Dtos.ReceiptDto;
import com.isp.sales.web.Dtos.SaleDto;
import com.isp.sales.web.Dtos.SaleSummaryDto;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.StockLine;
import com.isp.messaging.events.Contracts.StockReservationRequested;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.Year;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SaleService {

    private final SaleRepository sales;
    private final ProductInfoRepository products;
    private final ProductBranchInfoRepository productBranches;
    private final CustomerInfoRepository customers;
    private final SaleSagaService saga;
    private final OutboxService outbox;
    private final JdbcTemplate jdbc;
    private final Auditor auditor;
    private final BigDecimal taxRate;
    private final String storeName;
    private final String storeAddress;
    private final String storePhone;

    public SaleService(SaleRepository sales, ProductInfoRepository products,
                       ProductBranchInfoRepository productBranches, CustomerInfoRepository customers,
                       SaleSagaService saga, OutboxService outbox, JdbcTemplate jdbc, Auditor auditor,
                       @Value("${sales.tax-rate:0.00}") BigDecimal taxRate,
                       @Value("${sales.store.name:My Store}") String storeName,
                       @Value("${sales.store.address:}") String storeAddress,
                       @Value("${sales.store.phone:}") String storePhone) {
        this.sales = sales;
        this.products = products;
        this.productBranches = productBranches;
        this.customers = customers;
        this.saga = saga;
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.auditor = auditor;
        this.taxRate = taxRate;
        this.storeName = storeName;
        this.storeAddress = storeAddress;
        this.storePhone = storePhone;
    }

    // ------------------------------------------------------------ create
    /**
     * Prices always come from the server-side product copy, never from the client.
     * With an Idempotency-Key, a retried request returns the original sale instead of creating a second one.
     */
    @Transactional
    public SaleDto create(CreateSaleRequest req, String idempotencyKey, String cashierId, String cashierName,
                          UUID branchId) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = sales.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                if (!existing.get().getCashierId().equals(cashierId)) {
                    throw new BusinessException(HttpStatus.CONFLICT, "error.idempotency_conflict");
                }
                return SaleDto.from(existing.get());
            }
        }

        Map<LineKey, Integer> wanted = new LinkedHashMap<>();      // one line per (product, unit)
        req.items().forEach(i -> wanted.merge(new LineKey(i.productId(), i.forCases()), i.quantity(), Integer::sum));
        List<UUID> productIds = wanted.keySet().stream().map(LineKey::productId).distinct().toList();
        Map<UUID, ProductInfo> info = products.findAllById(productIds).stream()
                .collect(Collectors.toMap(ProductInfo::getProductId, Function.identity()));

        // only products made available in this branch can be sold here, at the branch price when there is one
        Map<UUID, ProductBranchInfo> inBranch = productBranches
                .findByBranchIdAndActiveTrueAndProductIdIn(branchId, productIds).stream()
                .collect(Collectors.toMap(ProductBranchInfo::getProductId, Function.identity()));

        CustomerInfo buyer = null;
        if (req.customerId() != null) {
            buyer = customers.findById(req.customerId()).filter(CustomerInfo::isActive)
                    .orElseThrow(() -> new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,
                            "error.customer_unavailable"));
        }
        boolean wholesaleBuyer = buyer != null && "WHOLESALE".equals(buyer.getPriceLevel());

        Sale sale = new Sale();
        sale.setBranchId(branchId);
        BigDecimal subtotal = BigDecimal.ZERO;
        for (Map.Entry<LineKey, Integer> e : wanted.entrySet()) {
            ProductInfo p = info.get(e.getKey().productId());
            ProductBranchInfo here = inBranch.get(e.getKey().productId());
            if (p == null || !p.isActive() || here == null) {
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "error.product_unavailable",
                        p == null ? e.getKey().productId().toString() : p.getSku());
            }
            if (e.getKey().cases() && !p.soldByCase()) {
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "error.case_not_available", p.getSku());
            }
            SaleLine line = new SaleLine();
            line.setProductId(p.getProductId());
            line.setSku(p.getSku());
            line.setProductName(p.getName());
            line.setQuantity(e.getValue());
            if (e.getKey().cases()) {
                // a case is sold at the case price: no customer price level, quantity breaks or branch unit price
                line.setUnit("CASE");
                line.setUnitsPerCase(p.getUnitsPerCase());
                line.setUnitPrice(p.getCasePrice());
                line.setLineTotal(SaleCalculator.lineTotal(p.getCasePrice(), e.getValue()));
                sale.addLine(line);
                subtotal = subtotal.add(line.getLineTotal());
                continue;
            }
            // Wholesale prices and quantity breaks are business-currency prices. A branch with its own price (for
            // example a branch in another currency) sells at that price, so they apply only where there is none.
            BigDecimal price = here.getPriceOverride() != null ? here.getPriceOverride()
                    : PriceResolver.unitPrice(p.getSellingPrice(), p.getWholesalePrice(), wholesaleBuyer,
                            p.getPriceTiers(), e.getValue());
            line.setUnitPrice(price);
            line.setLineTotal(SaleCalculator.lineTotal(price, e.getValue()));
            sale.addLine(line);
            subtotal = subtotal.add(line.getLineTotal());
        }

        if (buyer != null) {
            sale.setCustomerId(buyer.getCustomerId());
            sale.setCustomerName(buyer.getDisplayName());
        }

        BigDecimal discount = req.discountAmount() == null ? BigDecimal.ZERO : req.discountAmount();
        if (discount.compareTo(subtotal) > 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.discount_too_high");
        }
        var totals = SaleCalculator.totals(subtotal, discount, taxRate);
        sale.setSubtotal(totals.subtotal());
        sale.setDiscountAmount(totals.discount());
        sale.setTaxAmount(totals.tax());
        sale.setTotal(totals.total());
        sale.setNotes(req.notes());
        sale.setCashierId(cashierId);
        sale.setCashierName(cashierName);
        sale.setIdempotencyKey(idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey);
        long n = jdbc.queryForObject("select nextval('sale_number_seq')", Long.class);
        sale.setSaleNumber(String.format("S-%d-%06d", Year.now().getValue(), n));
        sales.saveAndFlush(sale);

        // step 1 of the saga: ask inventory to hold the stock
        List<StockLine> stockLines = wanted.entrySet().stream()
                .map(e -> new StockLine(e.getKey().productId(), e.getValue(), e.getKey().unit())).toList();
        outbox.publish(EventTopics.SALES, sale.getId().toString(), EventTypes.STOCK_RESERVATION_REQUESTED,
                new StockReservationRequested(sale.getId(), branchId, stockLines));
        // every line of this sale, in every service, carries the sale id as its correlation id
        auditor.save(auditor.line("SALES", "CREATE").entity("SALE", sale.getId(), sale.getSaleNumber())
                .branch(branchId).correlation(sale.getId().toString())
                .summary("Sale " + sale.getSaleNumber() + " created, total " + sale.getTotal())
                .after(Auditor.map("total", sale.getTotal(), "subtotal", sale.getSubtotal(),
                        "discount", sale.getDiscountAmount(), "tax", sale.getTaxAmount(),
                        "lines", sale.getLines().size(), "customer", sale.getCustomerName())));
        if (sale.getDiscountAmount().signum() > 0) {
            auditor.save(auditor.line("SALES", "DISCOUNT").entity("SALE", sale.getId(), sale.getSaleNumber())
                    .branch(branchId).correlation(sale.getId().toString())
                    .summary("Discount of " + sale.getDiscountAmount() + " given on sale " + sale.getSaleNumber())
                    .after(Auditor.map("discount", sale.getDiscountAmount(), "subtotal", sale.getSubtotal())));
        }
        return SaleDto.from(sale);
    }

    /** One line of a sale: a product sold in single units or in cases. */
    private record LineKey(UUID productId, boolean cases) {
        String unit() {
            return cases ? "CASE" : "UNIT";
        }
    }

    // ------------------------------------------------------------ cancel
    @Transactional
    public SaleDto cancel(UUID id, String reason, UUID branchFilter) {
        Sale s = sales.lockById(id).filter(x -> inBranch(x, branchFilter)).orElseThrow(this::notFound);
        if (!s.getStatus().cancellable()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.sale_not_cancellable", s.getStatus().name());
        }
        saga.cancel(s, reason);
        return SaleDto.from(s);
    }

    // ------------------------------------------------------------ reads
    @Transactional(readOnly = true)
    public SaleDto get(UUID id, UUID branchFilter) {
        return SaleDto.from(sales.findById(id).filter(x -> inBranch(x, branchFilter)).orElseThrow(this::notFound));
    }

    @Transactional(readOnly = true)
    public Page<SaleSummaryDto> search(UUID branchFilter, String q, SaleStatus status, UUID customerId, Instant from, Instant to,
                                       Pageable pageable) {
        Specification<Sale> spec = (r, query, cb) -> cb.conjunction();
        if (branchFilter != null) {
            spec = spec.and((r, query, cb) -> cb.equal(r.get("branchId"), branchFilter));
        }
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            spec = spec.and((r, query, cb) -> cb.or(cb.like(cb.lower(r.get("saleNumber")), like),
                    cb.like(cb.lower(cb.coalesce(r.<String>get("customerName"), "")), like)));
        }
        if (status != null) {
            spec = spec.and((r, query, cb) -> cb.equal(r.get("status"), status));
        }
        if (customerId != null) {
            spec = spec.and((r, query, cb) -> cb.equal(r.get("customerId"), customerId));
        }
        if (from != null) {
            spec = spec.and((r, query, cb) -> cb.greaterThanOrEqualTo(r.<Instant>get("createdAt"), from));
        }
        if (to != null) {
            spec = spec.and((r, query, cb) -> cb.lessThan(r.<Instant>get("createdAt"), to));
        }
        return sales.findAll(spec, pageable).map(SaleSummaryDto::from);
    }

    @Transactional(readOnly = true)
    public ReceiptDto receipt(UUID id, UUID branchFilter) {
        Sale s = sales.findById(id).filter(x -> inBranch(x, branchFilter)).orElseThrow(this::notFound);
        return ReceiptDto.from(s, storeName, storeAddress, storePhone);
    }

    @Transactional(readOnly = true)
    public Page<CatalogItemDto> catalog(UUID branchId, String q, UUID customerId, Pageable pageable) {
        boolean wholesaleBuyer = customerId != null && customers.findById(customerId)
                .map(c -> "WHOLESALE".equals(c.getPriceLevel())).orElse(false);
        String like = "%" + (q == null ? "" : q.trim().toLowerCase(Locale.ROOT)) + "%";
        Page<ProductInfo> page = products.searchActiveInBranch(branchId, like,
                PageRequest.of(pageable.getPageNumber(), Math.min(Math.max(pageable.getPageSize(), 1), 60),
                        org.springframework.data.domain.Sort.by("name")));
        Map<UUID, ProductBranchInfo> mine = productBranches.findByBranchIdAndActiveTrueAndProductIdIn(branchId,
                        page.getContent().stream().map(ProductInfo::getProductId).toList()).stream()
                .collect(Collectors.toMap(ProductBranchInfo::getProductId, Function.identity()));
        return page.map(p -> CatalogItemDto.from(p,
                mine.get(p.getProductId()) == null ? null : mine.get(p.getProductId()).getPriceOverride(),
                wholesaleBuyer));
    }

    /** null filter = head office looking at every branch. */
    private static boolean inBranch(Sale s, UUID branchFilter) {
        return branchFilter == null || branchFilter.equals(s.getBranchId());
    }

    private BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "error.sale_not_found");
    }
}
