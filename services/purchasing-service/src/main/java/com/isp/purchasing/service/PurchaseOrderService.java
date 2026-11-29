package com.isp.purchasing.service;

import com.isp.common.web.BusinessException;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.audit.AuditEvent;
import com.isp.purchasing.audit.Auditor;
import com.isp.messaging.events.Contracts.GoodsReceived;
import com.isp.messaging.events.Contracts.GoodsReceivedLine;
import com.isp.messaging.events.Contracts.PurchaseOrderStatusChanged;
import com.isp.purchasing.domain.GoodsReceipt;
import com.isp.purchasing.domain.PoApproval;
import com.isp.purchasing.domain.PoLine;
import com.isp.purchasing.domain.PoPolicy;
import com.isp.purchasing.domain.PoStatus;
import com.isp.purchasing.domain.ProductInfo;
import com.isp.purchasing.domain.PurchaseOrder;
import com.isp.purchasing.domain.ReceiptLine;
import com.isp.purchasing.domain.Supplier;
import com.isp.purchasing.repo.GoodsReceiptRepository;
import com.isp.purchasing.repo.PoPolicyRepository;
import com.isp.purchasing.repo.ProductBranchInfoRepository;
import com.isp.purchasing.repo.ProductInfoRepository;
import com.isp.purchasing.repo.PurchaseOrderRepository;
import com.isp.purchasing.web.Dtos.OrderableProductDto;
import com.isp.purchasing.web.Dtos.PoLineRequest;
import com.isp.purchasing.web.Dtos.PoRequest;
import com.isp.purchasing.web.Dtos.PolicyRequest;
import com.isp.purchasing.web.Dtos.ReceiveLineRequest;
import com.isp.purchasing.web.Dtos.ReceiveRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Purchase orders of a branch: draft, submit, tiered approval, receive into the branch's stock.
 * The branch always comes from the token (BranchScope); the approval limits are in the business currency.
 */
@Service
public class PurchaseOrderService {

    public static final String STEP_BRANCH = "BRANCH";
    public static final String STEP_HEAD_OFFICE = "HEAD_OFFICE";

    /** Who is acting: taken from the signed token by the controller. */
    public record Actor(String id, String name, UUID branchId, boolean headOffice, boolean canApprove,
                        boolean canApproveHq) { }

    private final PurchaseOrderRepository orders;
    private final GoodsReceiptRepository receipts;
    private final PoPolicyRepository policies;
    private final SupplierService suppliers;
    private final ProductInfoRepository products;
    private final ProductBranchInfoRepository productBranches;
    private final BranchClient branches;
    private final OutboxService outbox;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Auditor auditor;

    public PurchaseOrderService(PurchaseOrderRepository orders, GoodsReceiptRepository receipts,
                                PoPolicyRepository policies, SupplierService suppliers, ProductInfoRepository products,
                                ProductBranchInfoRepository productBranches, BranchClient branches,
                                OutboxService outbox, JdbcTemplate jdbc, Clock clock, Auditor auditor) {
        this.orders = orders;
        this.receipts = receipts;
        this.policies = policies;
        this.suppliers = suppliers;
        this.products = products;
        this.productBranches = productBranches;
        this.branches = branches;
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.clock = clock;
        this.auditor = auditor;
    }

    // ------------------------------------------------------------------ reads
    @Transactional(readOnly = true)
    public Page<PurchaseOrder> search(UUID branchId, PoStatus status, UUID supplierId, String q, Pageable pageable) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        return orders.search(branchId, status, supplierId, like, pageable);
    }

    /** @param branchFilter the caller's branch (null = head office looking at everything) */
    @Transactional(readOnly = true)
    public PurchaseOrder get(UUID id, UUID branchFilter) {
        PurchaseOrder p = orders.findById(id).orElseThrow(() -> notFound());
        if (branchFilter != null && !branchFilter.equals(p.getBranchId())) {
            throw notFound();
        }
        p.getLines().size();
        p.getApprovals().size();
        return p;
    }

    @Transactional(readOnly = true)
    public List<GoodsReceipt> receiptsOf(UUID poId) {
        List<GoodsReceipt> list = receipts.findByPoIdOrderByReceivedAtAsc(poId);
        list.forEach(r -> r.getLines().size());
        return list;
    }

    /** Products the branch can order: those assigned to it. */
    @Transactional(readOnly = true)
    public List<OrderableProductDto> orderable(UUID branchId) {
        Set<UUID> ids = productBranches.findByBranchIdAndActiveTrue(branchId).stream()
                .map(b -> b.getProductId()).collect(Collectors.toSet());
        return products.findAllById(ids).stream().filter(ProductInfo::isActive)
                .sorted(Comparator.comparing(ProductInfo::getName, String.CASE_INSENSITIVE_ORDER))
                .map(p -> new OrderableProductDto(p.getProductId(), p.getSku(), p.getName(), p.getPurchasePrice()))
                .toList();
    }

    // ------------------------------------------------------------------ policy
    @Transactional(readOnly = true)
    public PoPolicy policy() {
        return policies.findById((short) 1).orElseThrow();
    }

    @Transactional
    public PoPolicy updatePolicy(PolicyRequest r, Actor actor) {
        if (r.tier2Limit().compareTo(r.tier1Limit()) < 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.po_policy_invalid");
        }
        PoPolicy p = policy();
        Map<String, Object> oldPolicy = Auditor.map("tier1Limit", p.getTier1Limit(), "tier2Limit", p.getTier2Limit(),
                "allowSelfApproval", p.isAllowSelfApproval());
        p.setTier1Limit(r.tier1Limit().setScale(2, RoundingMode.HALF_UP));
        p.setTier2Limit(r.tier2Limit().setScale(2, RoundingMode.HALF_UP));
        p.setAllowSelfApproval(r.allowSelfApproval());
        p.setUpdatedBy(actor.name());
        p.setUpdatedAt(Instant.now(clock));
        PoPolicy saved = policies.save(p);
        auditor.save(auditor.line("PURCHASING", "POLICY_CHANGED").entity("PO_POLICY", null, "Approval policy")
                .summary("Purchase approval limits changed")
                .before(oldPolicy).after(Auditor.map("tier1Limit", saved.getTier1Limit(),
                        "tier2Limit", saved.getTier2Limit(), "allowSelfApproval", saved.isAllowSelfApproval())));
        return saved;
    }

    // ------------------------------------------------------------------ draft
    @Transactional
    public PurchaseOrder create(PoRequest r, Actor actor) {
        UUID branchId = requireBranch(actor);
        PurchaseOrder p = new PurchaseOrder();
        p.setNumber("PO-" + String.format("%06d", jdbc.queryForObject("select nextval('po_number_seq')", Long.class)));
        p.setBranchId(branchId);
        p.setOrderDate(LocalDate.now(clock));
        p.setCreatedBy(actor.id());
        p.setCreatedByName(actor.name());
        fill(p, r, branchId);
        PurchaseOrder saved = orders.save(p);      // the id is assigned, so save() merges: keep working with the managed copy
        publish(saved);
        audit(saved, "CREATE", AuditEvent.SUCCESS, "Purchase order " + saved.getNumber() + " created", null, null);
        return saved;
    }

    @Transactional
    public PurchaseOrder update(UUID id, PoRequest r, Actor actor) {
        PurchaseOrder p = mine(id, actor);
        if (p.getStatus() != PoStatus.DRAFT && p.getStatus() != PoStatus.REJECTED) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.po_not_editable");
        }
        fill(p, r, p.getBranchId());
        p.setStatus(PoStatus.DRAFT);                    // a rejected order is corrected and sent again
        p.setApprovalSteps(null);
        p.setApprovalIndex(0);
        p.setTotalConverted(null);
        p.setUpdatedAt(Instant.now(clock));
        publish(p);
        audit(p, "UPDATE", AuditEvent.SUCCESS, "Purchase order " + p.getNumber() + " edited", null, null);
        return p;
    }

    private void fill(PurchaseOrder p, PoRequest r, UUID branchId) {
        Supplier s = suppliers.find(r.supplierId());
        if (!s.isActive()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.po_supplier_inactive");
        }
        p.setSupplierId(s.getId());
        p.setSupplierName(s.getName());
        p.setCurrency(s.getCurrency() != null ? s.getCurrency() : branches.branch(branchId).currency());
        p.setExpectedDate(r.expectedDate());
        p.setNotes(r.notes());

        Set<UUID> ids = r.lines().stream().map(PoLineRequest::productId).collect(Collectors.toSet());
        if (ids.size() != r.lines().size()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.po_duplicate_product");
        }
        Set<UUID> inBranch = productBranches.findByBranchIdAndActiveTrueAndProductIdIn(branchId, ids).stream()
                .map(b -> b.getProductId()).collect(Collectors.toSet());
        Map<UUID, ProductInfo> info = products.findAllById(ids).stream()
                .collect(Collectors.toMap(ProductInfo::getProductId, Function.identity()));
        p.getLines().clear();
        BigDecimal subtotal = BigDecimal.ZERO;
        int n = 1;
        for (PoLineRequest lr : r.lines()) {
            ProductInfo pi = info.get(lr.productId());
            if (pi == null || !pi.isActive() || !inBranch.contains(lr.productId())) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.po_product_not_in_branch",
                        pi == null ? lr.productId().toString() : pi.getSku());
            }
            BigDecimal cost = lr.unitCost() != null ? lr.unitCost()
                    : pi.getPurchasePrice() != null ? pi.getPurchasePrice() : BigDecimal.ZERO;
            PoLine l = new PoLine();
            l.setLineNo(n++);
            l.setProductId(pi.getProductId());
            l.setSku(pi.getSku());
            l.setName(pi.getName());
            l.setQuantityOrdered(lr.quantity());
            l.setUnitCost(cost.setScale(4, RoundingMode.HALF_UP));
            p.getLines().add(l);
            subtotal = subtotal.add(l.getUnitCost().multiply(BigDecimal.valueOf(l.getQuantityOrdered())));
        }
        p.setSubtotal(subtotal.setScale(2, RoundingMode.HALF_UP));
    }

    // ------------------------------------------------------------------ approval
    /** Sends the draft for approval. The steps depend on the total, converted to the business currency. */
    @Transactional
    public PurchaseOrder submit(UUID id, Actor actor) {
        PurchaseOrder p = mine(id, actor);
        if (p.getStatus() != PoStatus.DRAFT) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.po_wrong_status");
        }
        String business = branches.defaultCurrency();
        BigDecimal converted = p.getSubtotal().multiply(branches.rate(p.getCurrency(), business, LocalDate.now(clock)))
                .setScale(2, RoundingMode.HALF_UP);
        PoPolicy pol = policy();
        String steps = converted.compareTo(pol.getTier1Limit()) <= 0 ? STEP_BRANCH
                : converted.compareTo(pol.getTier2Limit()) <= 0 ? STEP_BRANCH + "," + STEP_HEAD_OFFICE
                : STEP_HEAD_OFFICE;
        p.setTotalConverted(converted);
        p.setApprovalSteps(steps);
        p.setApprovalIndex(0);
        p.setStatus(PoStatus.PENDING_APPROVAL);
        p.setSubmittedAt(Instant.now(clock));
        p.setUpdatedAt(Instant.now(clock));
        publish(p);
        audit(p, "SUBMIT", AuditEvent.SUCCESS, "Purchase order " + p.getNumber() + " sent for approval", null,
                Auditor.map("steps", steps, "totalConverted", converted));
        return p;
    }

    @Transactional
    public PurchaseOrder approve(UUID id, String comment, Actor actor) {
        PurchaseOrder p = lock(id);
        String step = checkApprover(p, actor);
        record(p, step, "APPROVED", comment, actor);
        p.setApprovalIndex(p.getApprovalIndex() + 1);
        if (p.getApprovalIndex() >= p.steps().size()) {
            p.setStatus(PoStatus.APPROVED);
        }
        p.setUpdatedAt(Instant.now(clock));
        publish(p);
        audit(p, "APPROVE", AuditEvent.SUCCESS, "Purchase order " + p.getNumber() + " approved at step " + step,
                comment, Auditor.map("step", step));
        return p;
    }

    @Transactional
    public PurchaseOrder reject(UUID id, String comment, Actor actor) {
        if (comment == null || comment.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.po_comment_required");
        }
        PurchaseOrder p = lock(id);
        String step = checkApprover(p, actor);
        record(p, step, "REJECTED", comment, actor);
        p.setStatus(PoStatus.REJECTED);
        p.setUpdatedAt(Instant.now(clock));
        publish(p);
        audit(p, "REJECT", AuditEvent.SUCCESS, "Purchase order " + p.getNumber() + " rejected at step " + step,
                comment, Auditor.map("step", step));
        return p;
    }

    /** Right step, right person, and not your own order (unless the policy allows it). */
    private String checkApprover(PurchaseOrder p, Actor actor) {
        String step = p.currentStep();
        if (step == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.po_wrong_status");
        }
        boolean allowed = STEP_HEAD_OFFICE.equals(step)
                ? actor.headOffice() && actor.canApproveHq()
                : (actor.canApprove() && p.getBranchId().equals(actor.branchId()))
                    || (actor.headOffice() && actor.canApproveHq());
        if (!allowed) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.po_not_your_step");
        }
        if (!policy().isAllowSelfApproval() && actor.id().equals(p.getCreatedBy())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.po_self_approval");
        }
        return step;
    }

    private void record(PurchaseOrder p, String step, String decision, String comment, Actor actor) {
        PoApproval a = new PoApproval();
        a.setStep(step);
        a.setDecision(decision);
        a.setById(actor.id());
        a.setByName(actor.name());
        a.setDecidedAt(Instant.now(clock));
        a.setComment(comment == null || comment.isBlank() ? null : comment.trim());
        p.getApprovals().add(a);
    }

    // ------------------------------------------------------------------ cancel / close
    @Transactional
    public PurchaseOrder cancel(UUID id, Actor actor) {
        PurchaseOrder p = mineLocked(id, actor);
        if (p.getStatus() == PoStatus.PARTIALLY_RECEIVED || p.getStatus() == PoStatus.RECEIVED
                || p.getStatus() == PoStatus.CLOSED || p.getStatus() == PoStatus.CANCELLED) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.po_wrong_status");
        }
        String was = p.getStatus().name();
        p.setStatus(PoStatus.CANCELLED);
        p.setUpdatedAt(Instant.now(clock));
        publish(p);
        audit(p, "CANCEL", AuditEvent.SUCCESS, "Purchase order " + p.getNumber() + " cancelled", null,
                Auditor.map("status", was));
        return p;
    }

    /** Nothing more will arrive: closes a partly received order. */
    @Transactional
    public PurchaseOrder close(UUID id, Actor actor) {
        PurchaseOrder p = mineLocked(id, actor);
        if (p.getStatus() != PoStatus.PARTIALLY_RECEIVED) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.po_wrong_status");
        }
        p.setStatus(PoStatus.CLOSED);
        p.setUpdatedAt(Instant.now(clock));
        publish(p);
        audit(p, "CLOSE", AuditEvent.SUCCESS, "Purchase order " + p.getNumber() + " closed with items still due", null,
                Auditor.map("status", "PARTIALLY_RECEIVED"));
        return p;
    }

    // ------------------------------------------------------------------ receiving
    /**
     * Records goods that arrived. Quantities cannot exceed what is still due. Costs are converted to the branch
     * currency with the manual rate of today; the event carries the converted cost so stock is valued in the branch
     * currency.
     */
    @Transactional
    public GoodsReceipt receive(UUID id, ReceiveRequest r, Actor actor) {
        PurchaseOrder p = mineLocked(id, actor);
        if (p.getStatus() != PoStatus.APPROVED && p.getStatus() != PoStatus.PARTIALLY_RECEIVED) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.po_wrong_status");
        }
        Map<UUID, PoLine> byId = p.getLines().stream().collect(Collectors.toMap(PoLine::getId, Function.identity()));
        Map<UUID, Integer> qty = new HashMap<>();
        for (ReceiveLineRequest lr : r.lines()) {
            PoLine l = byId.get(lr.poLineId());
            if (l == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.po_line_not_found");
            }
            int total = qty.merge(l.getId(), lr.quantity(), Integer::sum);
            if (total > l.remaining()) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.po_over_receipt", l.getSku(), l.remaining());
            }
        }
        String branchCurrency = branches.branch(p.getBranchId()).currency();
        BigDecimal rate = branches.rate(p.getCurrency(), branchCurrency, LocalDate.now(clock));

        GoodsReceipt g = new GoodsReceipt();
        g.setNumber("GR-" + String.format("%06d", jdbc.queryForObject("select nextval('receipt_number_seq')", Long.class)));
        g.setPoId(p.getId());
        g.setBranchId(p.getBranchId());
        g.setPoCurrency(p.getCurrency());
        g.setBranchCurrency(branchCurrency);
        g.setRate(rate);
        g.setReceivedBy(actor.id());
        g.setReceivedByName(actor.name());
        g.setReceivedAt(Instant.now(clock));
        g.setNotes(r.notes());
        List<GoodsReceivedLine> eventLines = new ArrayList<>();
        for (Map.Entry<UUID, Integer> e : qty.entrySet()) {
            PoLine l = byId.get(e.getKey());
            l.setQuantityReceived(l.getQuantityReceived() + e.getValue());
            ReceiptLine rl = new ReceiptLine();
            rl.setPoLineId(l.getId());
            rl.setProductId(l.getProductId());
            rl.setSku(l.getSku());
            rl.setName(l.getName());
            rl.setQuantity(e.getValue());
            rl.setUnitCost(l.getUnitCost());
            rl.setUnitCostBranch(l.getUnitCost().multiply(rate).setScale(4, RoundingMode.HALF_UP));
            g.getLines().add(rl);
            eventLines.add(new GoodsReceivedLine(l.getProductId(), e.getValue(), rl.getUnitCostBranch()));
        }
        receipts.save(g);
        p.setStatus(p.fullyReceived() ? PoStatus.RECEIVED : PoStatus.PARTIALLY_RECEIVED);
        p.setUpdatedAt(Instant.now(clock));
        outbox.publish(EventTopics.PURCHASING, p.getId().toString(), EventTypes.GOODS_RECEIVED,
                new GoodsReceived(g.getId(), g.getNumber(), p.getId(), p.getNumber(), p.getSupplierId(),
                        p.getBranchId(), branchCurrency, actor.name(), g.getReceivedAt(), eventLines));
        publish(p);
        audit(p, "RECEIVE", AuditEvent.SUCCESS, "Goods received on " + p.getNumber() + " (" + g.getNumber() + ")", null,
                Auditor.map("receipt", g.getNumber(), "lines", eventLines.size(), "status", p.getStatus().name()));
        return g;
    }

    // ------------------------------------------------------------------ helpers
    private static UUID requireBranch(Actor actor) {
        if (actor.branchId() == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.branch_required");
        }
        return actor.branchId();
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "error.po_not_found");
    }

    private PurchaseOrder lock(UUID id) {
        PurchaseOrder p = orders.lockById(id).orElseThrow(PurchaseOrderService::notFound);
        p.getLines().size();
        p.getApprovals().size();
        return p;
    }

    /** An order of the caller's working branch (another branch's order does not exist for them). */
    private PurchaseOrder mine(UUID id, Actor actor) {
        UUID branch = requireBranch(actor);
        PurchaseOrder p = lock(id);
        if (!branch.equals(p.getBranchId())) {
            throw notFound();
        }
        return p;
    }

    private PurchaseOrder mineLocked(UUID id, Actor actor) {
        return mine(id, actor);
    }

    private void audit(PurchaseOrder p, String action, String outcome, String summary, String reason,
                       Map<String, Object> before) {
        auditor.save(auditor.line("PURCHASING", action).entity("PURCHASE_ORDER", p.getId(), p.getNumber())
                .branch(p.getBranchId()).correlation(p.getId().toString()).outcome(outcome).summary(summary)
                .reason(reason).before(before).after(Auditor.map("status", p.getStatus().name(),
                        "supplier", p.getSupplierId(), "subtotal", p.getSubtotal(), "currency", p.getCurrency())));
    }

    private void publish(PurchaseOrder p) {
        outbox.publish(EventTopics.PURCHASING, p.getId().toString(), EventTypes.PURCHASE_ORDER_STATUS_CHANGED,
                new PurchaseOrderStatusChanged(p.getId(), p.getNumber(), p.getBranchId(), p.getSupplierId(),
                        p.getStatus().name(), p.getCurrency(), p.getSubtotal(), Instant.now(clock)));
    }
}
