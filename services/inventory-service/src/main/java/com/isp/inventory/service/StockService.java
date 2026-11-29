package com.isp.inventory.service;

import com.isp.common.web.BusinessException;
import com.isp.inventory.audit.Auditor;
import com.isp.inventory.domain.MovementType;
import com.isp.inventory.domain.StockItem;
import com.isp.inventory.domain.StockMovement;
import com.isp.inventory.repo.StockItemRepository;
import com.isp.inventory.repo.StockMovementRepository;
import com.isp.messaging.audit.AuditEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Manual stock operations (stock in/out, adjustments, thresholds) and read models for the UI. */
@Service
public class StockService {

    private final StockItemRepository items;
    private final StockMovementRepository movements;
    private final StockLedger ledger;
    private final JdbcTemplate jdbc;
    private final Auditor auditor;

    public StockService(StockItemRepository items, StockMovementRepository movements, StockLedger ledger,
                        JdbcTemplate jdbc, Auditor auditor) {
        this.items = items;
        this.movements = movements;
        this.ledger = ledger;
        this.jdbc = jdbc;
        this.auditor = auditor;
    }

    // ------------------------------------------------------------ reads
    @Transactional(readOnly = true)
    public Page<StockItem> search(UUID branchId, String q, boolean lowStock, boolean outOfStock, Pageable pageable) {
        return search(branchId, q, lowStock, outOfStock, null, pageable);
    }

    /** productType RETAIL or WHOLESALE narrows the list (null = both). */
    @Transactional(readOnly = true)
    public Page<StockItem> search(UUID branchId, String q, boolean lowStock, boolean outOfStock, String productType,
                                  Pageable pageable) {
        Specification<StockItem> spec = (root, query, cb) -> cb.isTrue(root.<Boolean>get("assigned"));
        if (branchId != null) {
            spec = spec.and((r, qr, cb) -> cb.equal(r.get("branchId"), branchId));
        }
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            spec = spec.and((r, qr, cb) -> cb.or(cb.like(cb.lower(r.get("sku")), like),
                    cb.like(cb.lower(r.get("productName")), like)));
        }
        if (productType != null && !productType.isBlank()) {
            String type = productType.trim().toUpperCase(Locale.ROOT);
            spec = spec.and((r, qr, cb) -> cb.equal(r.get("productType"), type));
        }
        if (lowStock) {
            spec = spec.and((r, qr, cb) -> cb.and(cb.greaterThan(r.<Integer>get("minStockLevel"), 0),
                    cb.greaterThan(r.<Integer>get("quantityOnHand"), 0),
                    cb.lessThanOrEqualTo(r.<Integer>get("quantityOnHand"), r.<Integer>get("minStockLevel"))));
        }
        if (outOfStock) {
            spec = spec.and((r, qr, cb) -> cb.and(cb.equal(r.<Integer>get("quantityOnHand"), 0),
                    cb.equal(r.<Integer>get("caseOnHand"), 0)));
        }
        return items.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public StockItem get(UUID branchId, UUID productId) {
        return items.findByBranchIdAndProductId(branchId, productId).filter(StockItem::isAssigned)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.stock_item_not_found"));
    }

    @Transactional(readOnly = true)
    public Page<StockMovement> movements(UUID branchId, UUID productId, MovementType type, Instant from, Instant to,
                                         Pageable pageable) {
        Instant f = from == null ? Instant.EPOCH : from;
        Instant t = to == null ? Instant.now().plusSeconds(86400) : to;
        return movements.search(branchId, productId, type, f, t, pageable);
    }

    public record Dashboard(long totalProducts, long totalStockUnits, long lowStockProducts, long outOfStockProducts,
                            BigDecimal inventoryValue, List<StockMovement> recentMovements) { }

    /** Low stock = 0 < onHand <= min level (min level > 0). Out of stock = onHand = 0. Value = sum(onHand x avg cost). */
    @Transactional(readOnly = true)
    public Dashboard dashboard(UUID branchId) {
        String where = branchId == null ? "where assigned" : "where assigned and branch_id = ?";
        String sql = """
                select count(*) filter (where active) as total_products,
                       coalesce(sum(quantity_on_hand), 0) as total_units,
                       count(*) filter (where active and quantity_on_hand = 0 and case_on_hand = 0) as out_of_stock,
                       count(*) filter (where active and quantity_on_hand > 0 and min_stock_level > 0
                                          and quantity_on_hand <= min_stock_level) as low_stock,
                       coalesce(sum(quantity_on_hand * average_cost + case_on_hand * case_average_cost), 0) as inventory_value
                from stock_items """ + where;
        Map<String, Object> row = branchId == null ? jdbc.queryForMap(sql) : jdbc.queryForMap(sql, branchId);
        return new Dashboard(((Number) row.get("total_products")).longValue(),
                ((Number) row.get("total_units")).longValue(),
                ((Number) row.get("low_stock")).longValue(),
                ((Number) row.get("out_of_stock")).longValue(),
                ((BigDecimal) row.get("inventory_value")).setScale(2, java.math.RoundingMode.HALF_UP),
                branchId == null ? movements.findTop10ByOrderByCreatedAtDesc()
                        : movements.findTop10ByBranchIdOrderByCreatedAtDesc(branchId));
    }

    // ------------------------------------------------------------ writes
    @Transactional
    public StockMovement stockIn(UUID branchId, UUID productId, int quantity, BigDecimal unitCost, String reference, String user) {
        requirePositive(quantity);
        StockItem item = lock(branchId, productId);
        int before = item.getQuantityOnHand();
        item.receive(quantity, unitCost);
        StockMovement m = ledger.record(item, MovementType.STOCK_IN, quantity, unitCost, reference, null, user);
        audit(item, "STOCK_IN", "Received " + quantity + " of " + item.getSku(), reference, before, item.getQuantityOnHand(),
                Auditor.map("quantity", quantity, "unitCost", unitCost));
        return m;
    }

    @Transactional
    public StockMovement stockOut(UUID branchId, UUID productId, int quantity, String reference, String reason, String user) {
        requirePositive(quantity);
        StockItem item = lock(branchId, productId);
        if (item.available() < quantity) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.insufficient_stock", item.available());
        }
        int before = item.getQuantityOnHand();
        item.remove(quantity);
        StockMovement m = ledger.record(item, MovementType.STOCK_OUT, -quantity, item.getAverageCost(), reference, reason, user);
        audit(item, "STOCK_OUT", "Removed " + quantity + " of " + item.getSku(), reason, before, item.getQuantityOnHand(),
                Auditor.map("quantity", quantity, "reference", reference));
        return m;
    }

    /** Physical count correction: sets the on-hand quantity. A reason is mandatory (audit trail). */
    @Transactional
    public StockMovement adjust(UUID branchId, UUID productId, int newQuantity, String reason, String user) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.reason_required");
        }
        StockItem item = lock(branchId, productId);
        if (newQuantity < item.getReservedQuantity()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.adjust_below_reserved", item.getReservedQuantity());
        }
        int before = item.getQuantityOnHand();
        int delta = newQuantity - before;
        item.setQuantityOnHand(newQuantity);
        StockMovement m = ledger.record(item, MovementType.ADJUSTMENT, delta, item.getAverageCost(), null, reason.trim(), user);
        audit(item, "ADJUSTMENT", "Stock of " + item.getSku() + " corrected from " + before + " to " + newQuantity,
                reason.trim(), before, newQuantity, Auditor.map("delta", delta, "unitCost", item.getAverageCost()));
        return m;
    }

    /** Cases of a wholesale product received. Quantity is a number of cases; the cost is per case. */
    @Transactional
    public StockMovement caseStockIn(UUID branchId, UUID productId, int cases, BigDecimal costPerCase, String reference,
                                     String user) {
        if (cases <= 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.case_quantity_invalid");
        }
        StockItem item = lock(branchId, productId);
        requireWholesale(item);
        int before = item.getCaseOnHand();
        item.receiveCases(cases, costPerCase);
        StockMovement m = ledger.record(item, MovementType.CASE_STOCK_IN, cases, costPerCase, reference, null, user);
        audit(item, "CASE_STOCK_IN", "Received " + cases + " case(s) of " + item.getSku(), reference, before,
                item.getCaseOnHand(), Auditor.map("cases", cases, "costPerCase", costPerCase));
        return m;
    }

    /** Correction of the counted number of cases (a reason is mandatory). */
    @Transactional
    public StockMovement caseAdjust(UUID branchId, UUID productId, int newCases, String reason, String user) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.reason_required");
        }
        if (newCases < 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.case_adjust_below_zero");
        }
        StockItem item = lock(branchId, productId);
        requireWholesale(item);
        if (newCases < item.getCaseReserved()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.case_adjust_below_reserved", item.getCaseReserved());
        }
        int before = item.getCaseOnHand();
        int delta = newCases - before;
        item.setCaseOnHand(newCases);
        StockMovement m = ledger.record(item, MovementType.CASE_ADJUSTMENT, delta, item.getCaseAverageCost(), null, reason.trim(), user);
        audit(item, "CASE_ADJUSTMENT", "Cases of " + item.getSku() + " corrected from " + before + " to " + newCases,
                reason.trim(), before, newCases, Auditor.map("delta", delta));
        return m;
    }

    private static void requireWholesale(StockItem item) {
        if (!item.isWholesale()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.not_wholesale");
        }
    }

    @Transactional
    public StockItem setMinLevel(UUID branchId, UUID productId, int minStockLevel) {
        StockItem item = lock(branchId, productId);
        int old = item.getMinStockLevel();
        item.setMinStockLevel(minStockLevel);
        ledger.checkLowStock(item);
        auditor.save(auditor.line("INVENTORY", "MIN_LEVEL_CHANGED").entity("STOCK_ITEM", item.getProductId(), item.getSku())
                .branch(branchId).summary("Minimum stock level of " + item.getSku() + " changed")
                .before(Auditor.map("minStockLevel", old)).after(Auditor.map("minStockLevel", minStockLevel)));
        return item;
    }

    /** One INVENTORY audit line for a manual stock change; the product id is the shared reference for the movement. */
    private void audit(StockItem item, String action, String summary, String reason, int before, int after,
                       Map<String, Object> details) {
        Map<String, Object> afterMap = new java.util.LinkedHashMap<>(details);
        afterMap.put("onHand", after);
        auditor.save(auditor.line("INVENTORY", action).entity("STOCK_ITEM", item.getProductId(), item.getSku())
                .branch(item.getBranchId()).outcome(AuditEvent.SUCCESS).summary(summary).reason(reason)
                .before(Auditor.map("onHand", before)).after(afterMap));
    }

    private StockItem lock(UUID branchId, UUID productId) {
        return items.lockById(branchId, productId).filter(StockItem::isAssigned)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.stock_item_not_found"));
    }

    private static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.invalid_quantity");
        }
    }
}
