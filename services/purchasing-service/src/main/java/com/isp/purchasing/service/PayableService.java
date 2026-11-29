package com.isp.purchasing.service;

import com.isp.common.web.BusinessException;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.audit.AuditEvent;
import com.isp.purchasing.audit.Auditor;
import com.isp.messaging.events.Contracts.SupplierBillStatusChanged;
import com.isp.messaging.events.Contracts.SupplierPaymentEvent;
import com.isp.purchasing.domain.BillStatus;
import com.isp.purchasing.domain.PoStatus;
import com.isp.purchasing.domain.PurchaseOrder;
import com.isp.purchasing.domain.Supplier;
import com.isp.purchasing.domain.SupplierBill;
import com.isp.purchasing.domain.SupplierPayment;
import com.isp.purchasing.repo.PurchaseOrderRepository;
import com.isp.purchasing.repo.SupplierBillRepository;
import com.isp.purchasing.repo.SupplierPaymentRepository;
import com.isp.purchasing.web.Dtos.AgingDto;
import com.isp.purchasing.web.Dtos.AgingRow;
import com.isp.purchasing.web.Dtos.BillRequest;
import com.isp.purchasing.web.Dtos.BillableOrderDto;
import com.isp.purchasing.web.Dtos.PayRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Accounts payable of a branch: supplier bills, payments, voids and the aging.
 * The branch always comes from the token. A bill is in the currency of the supplier or of the linked order
 * and is paid in that currency; nothing is converted here.
 */
@Service
public class PayableService {

    public record Actor(String id, String name, UUID branchId, boolean headOffice) { }

    private static final EnumSet<BillStatus> UNPAID = EnumSet.of(BillStatus.OPEN, BillStatus.PARTIALLY_PAID);

    private final SupplierBillRepository bills;
    private final SupplierPaymentRepository payments;
    private final PurchaseOrderRepository orders;
    private final SupplierService suppliers;
    private final OutboxService outbox;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Auditor auditor;

    public PayableService(SupplierBillRepository bills, SupplierPaymentRepository payments,
                          PurchaseOrderRepository orders, SupplierService suppliers, OutboxService outbox,
                          JdbcTemplate jdbc, Clock clock, Auditor auditor) {
        this.bills = bills;
        this.payments = payments;
        this.orders = orders;
        this.suppliers = suppliers;
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.clock = clock;
        this.auditor = auditor;
    }

    // ------------------------------------------------------------------ reads
    @Transactional(readOnly = true)
    public Page<SupplierBill> search(UUID branchId, BillStatus status, UUID supplierId, boolean overdueOnly,
                                     String q, Pageable pageable) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        return bills.search(branchId, status, supplierId, overdueOnly ? LocalDate.now(clock) : null, like, pageable);
    }

    @Transactional(readOnly = true)
    public SupplierBill get(UUID id, UUID branchFilter) {
        SupplierBill b = bills.findById(id).orElseThrow(PayableService::notFound);
        if (branchFilter != null && !branchFilter.equals(b.getBranchId())) {
            throw notFound();
        }
        return b;
    }

    @Transactional(readOnly = true)
    public List<SupplierPayment> paymentsOf(UUID billId) {
        return payments.findByBillIdOrderByCreatedAtAsc(billId);
    }

    /** Orders of the branch with goods received and value still to be billed. */
    @Transactional(readOnly = true)
    public List<BillableOrderDto> billableOrders(UUID branchId) {
        List<BillableOrderDto> out = new ArrayList<>();
        for (PurchaseOrder p : orders.search(branchId, null, null, null, Pageable.unpaged()).getContent()) {
            if (!receivedStatus(p.getStatus())) {
                continue;
            }
            BigDecimal received = receivedValue(p);
            BigDecimal billed = billedOn(p.getId());
            if (received.compareTo(billed) <= 0) {
                continue;
            }
            Supplier s = suppliers.find(p.getSupplierId());
            out.add(new BillableOrderDto(p.getId(), p.getNumber(), p.getSupplierId(), p.getSupplierName(),
                    p.getCurrency(), received, billed, s.getPaymentTermsDays()));
        }
        out.sort(Comparator.comparing(BillableOrderDto::number).reversed());
        return out;
    }

    // ------------------------------------------------------------------ bills
    @Transactional
    public SupplierBill create(BillRequest r, Actor actor) {
        UUID branchId = requireBranch(actor);
        BigDecimal tax = r.tax() == null ? BigDecimal.ZERO : r.tax();
        BigDecimal total = r.subtotal().add(tax);
        if (total.signum() <= 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.ap_amount_invalid");
        }
        SupplierBill b = new SupplierBill();
        Supplier supplier;
        if (r.purchaseOrderId() != null) {
            PurchaseOrder p = orders.findById(r.purchaseOrderId()).orElseThrow(() ->
                    new BusinessException(HttpStatus.NOT_FOUND, "error.po_not_found"));
            if (!branchId.equals(p.getBranchId())) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "error.po_not_found");
            }
            if (!receivedStatus(p.getStatus()) || !p.anyReceived()) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.ap_po_not_received");
            }
            BigDecimal received = receivedValue(p);
            // what has already been billed plus this bill cannot be more than the goods actually received
            if (billedOn(p.getId()).add(r.subtotal()).compareTo(received) > 0) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.ap_over_billed", received.toPlainString(),
                        p.getCurrency());
            }
            supplier = suppliers.find(p.getSupplierId());
            b.setPoId(p.getId());
            b.setPoNumber(p.getNumber());
            b.setCurrency(p.getCurrency());
            b.setReceivedValue(received);
        } else {
            if (r.supplierId() == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.ap_supplier_required");
            }
            supplier = suppliers.find(r.supplierId());
            b.setCurrency(r.currency() != null ? r.currency() : supplier.getCurrency());
        }
        if (bills.existsBySupplierIdAndSupplierInvoiceNoIgnoreCaseAndStatusNot(supplier.getId(),
                r.supplierInvoiceNo().trim(), BillStatus.VOID)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.ap_duplicate_invoice", r.supplierInvoiceNo().trim());
        }
        LocalDate today = LocalDate.now(clock);
        if (r.invoiceDate().isAfter(today)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.ap_future_date");
        }
        LocalDate due = r.dueDate() != null ? r.dueDate() : r.invoiceDate().plusDays(supplier.getPaymentTermsDays());
        if (due.isBefore(r.invoiceDate())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.ap_due_before_invoice");
        }
        b.setNumber("BL-" + String.format("%06d", jdbc.queryForObject("select nextval('bill_number_seq')", Long.class)));
        b.setBranchId(branchId);
        b.setSupplierId(supplier.getId());
        b.setSupplierName(supplier.getName());
        b.setSupplierInvoiceNo(r.supplierInvoiceNo().trim());
        b.setInvoiceDate(r.invoiceDate());
        b.setDueDate(due);
        b.setSubtotal(r.subtotal());
        b.setTax(tax);
        b.setTotal(total);
        b.setNotes(r.notes());
        b.setCreatedBy(actor.id());
        b.setCreatedByName(actor.name());
        b.setCreatedAt(Instant.now(clock));
        b.setUpdatedAt(b.getCreatedAt());
        SupplierBill saved = bills.save(b);
        publish(saved);
        auditBill(saved, "BILL_CREATE", "Supplier bill " + saved.getNumber() + " recorded, total " + saved.getTotal(),
                null, null, Auditor.map("supplierInvoiceNo", saved.getSupplierInvoiceNo(), "total", saved.getTotal(),
                        "currency", saved.getCurrency(), "dueDate", saved.getDueDate(), "po", saved.getPoNumber()));
        return saved;
    }

    @Transactional
    public SupplierBill voidBill(UUID id, String reason, Actor actor) {
        SupplierBill b = lock(id, actor);
        if (b.getStatus() == BillStatus.VOID) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.ap_wrong_status");
        }
        if (b.getAmountPaid().signum() > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.ap_void_has_payments");
        }
        String wasStatus = b.getStatus().name();
        b.setStatus(BillStatus.VOID);
        b.setVoidReason(reason);
        b.setUpdatedAt(Instant.now(clock));
        publish(b);
        auditBill(b, "BILL_VOID", "Supplier bill " + b.getNumber() + " voided", reason,
                Auditor.map("status", wasStatus), Auditor.map("status", "VOID"));
        return b;
    }

    // ------------------------------------------------------------------ payments
    @Transactional
    public SupplierPayment pay(UUID billId, PayRequest r, Actor actor) {
        SupplierBill b = lock(billId, actor);
        if (!UNPAID.contains(b.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.ap_wrong_status");
        }
        if (r.amount().compareTo(b.outstanding()) > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.ap_over_payment", b.outstanding().toPlainString(),
                    b.getCurrency());
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate paidOn = r.paidOn() != null ? r.paidOn() : today;
        if (paidOn.isAfter(today)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.ap_future_date");
        }
        SupplierPayment p = new SupplierPayment();
        p.setNumber("SP-" + String.format("%06d",
                jdbc.queryForObject("select nextval('supplier_payment_seq')", Long.class)));
        p.setBillId(b.getId());
        p.setBranchId(b.getBranchId());
        p.setAmount(r.amount());
        p.setMethod(r.method());
        p.setPaidOn(paidOn);
        p.setReference(r.reference());
        p.setPaidBy(actor.id());
        p.setPaidByName(actor.name());
        p.setCreatedAt(Instant.now(clock));
        SupplierPayment saved = payments.save(p);
        b.setAmountPaid(b.getAmountPaid().add(r.amount()));
        b.refreshStatus();
        b.setUpdatedAt(Instant.now(clock));
        publishPayment(EventTypes.SUPPLIER_PAYMENT_RECORDED, b, saved);
        publish(b);
        auditBill(b, "BILL_PAYMENT", "Payment " + saved.getNumber() + " of " + saved.getAmount() + " on bill "
                + b.getNumber(), null, null, Auditor.map("payment", saved.getNumber(), "amount", saved.getAmount(),
                "method", saved.getMethod(), "reference", saved.getReference(), "billStatus", b.getStatus().name()));
        return saved;
    }

    @Transactional
    public SupplierPayment voidPayment(UUID paymentId, String reason, Actor actor) {
        SupplierPayment p = payments.findById(paymentId).orElseThrow(PayableService::notFound);
        SupplierBill b = lock(p.getBillId(), actor);
        if (p.isVoided() || b.getStatus() == BillStatus.VOID) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.ap_wrong_status");
        }
        p.setVoided(true);
        p.setVoidReason(reason);
        p.setVoidedByName(actor.name());
        p.setVoidedAt(Instant.now(clock));
        b.setAmountPaid(b.getAmountPaid().subtract(p.getAmount()));
        b.refreshStatus();
        b.setUpdatedAt(Instant.now(clock));
        publishPayment(EventTypes.SUPPLIER_PAYMENT_VOIDED, b, p);
        publish(b);
        auditBill(b, "BILL_PAYMENT_VOID", "Payment " + p.getNumber() + " of " + p.getAmount() + " voided on bill "
                + b.getNumber(), reason, Auditor.map("voided", false),
                Auditor.map("voided", true, "amount", p.getAmount(), "billStatus", b.getStatus().name()));
        return p;
    }

    // ------------------------------------------------------------------ aging
    /** Money still owed, by supplier and currency, in buckets of days past the due date. */
    @Transactional(readOnly = true)
    public AgingDto aging(UUID branchId, LocalDate asOf) {
        LocalDate day = asOf != null ? asOf : LocalDate.now(clock);
        Map<String, BigDecimal[]> bySupplier = new LinkedHashMap<>();
        Map<String, BigDecimal[]> byCurrency = new LinkedHashMap<>();
        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, int[]> currencyCounts = new LinkedHashMap<>();
        Map<String, String[]> names = new LinkedHashMap<>();
        for (SupplierBill b : bills.findOpen(branchId, UNPAID)) {
            BigDecimal owed = b.outstanding();
            int bucket = bucket(ChronoUnit.DAYS.between(b.getDueDate(), day));
            String key = b.getCurrency() + "|" + b.getSupplierId();
            bySupplier.computeIfAbsent(key, k -> zeros())[bucket] = bySupplier.get(key)[bucket].add(owed);
            names.putIfAbsent(key, new String[] {b.getCurrency(), b.getSupplierId().toString(), b.getSupplierName()});
            counts.computeIfAbsent(key, k -> new int[1])[0]++;
            byCurrency.computeIfAbsent(b.getCurrency(), k -> zeros())[bucket] =
                    byCurrency.get(b.getCurrency())[bucket].add(owed);
            currencyCounts.computeIfAbsent(b.getCurrency(), k -> new int[1])[0]++;
        }
        List<AgingRow> rows = new ArrayList<>();
        bySupplier.forEach((k, v) -> {
            String[] n = names.get(k);
            rows.add(row(n[0], UUID.fromString(n[1]), n[2], v, counts.get(k)[0]));
        });
        rows.sort(Comparator.comparing(AgingRow::currency).thenComparing(AgingRow::total, Comparator.reverseOrder()));
        List<AgingRow> totals = new ArrayList<>();
        byCurrency.forEach((c, v) -> totals.add(row(c, null, null, v, currencyCounts.get(c)[0])));
        return new AgingDto(day, rows, totals);
    }

    /** 0 not yet due, 1: 1-30 days late, 2: 31-60, 3: 61-90, 4: over 90. */
    static int bucket(long daysLate) {
        return daysLate <= 0 ? 0 : daysLate <= 30 ? 1 : daysLate <= 60 ? 2 : daysLate <= 90 ? 3 : 4;
    }

    // ------------------------------------------------------------------ helpers
    private static BigDecimal[] zeros() {
        BigDecimal[] a = new BigDecimal[5];
        java.util.Arrays.fill(a, BigDecimal.ZERO);
        return a;
    }

    private static AgingRow row(String currency, UUID supplierId, String name, BigDecimal[] v, int count) {
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal x : v) {
            total = total.add(x);
        }
        return new AgingRow(currency, supplierId, name, v[0], v[1], v[2], v[3], v[4], total, count);
    }

    private static boolean receivedStatus(PoStatus s) {
        return s == PoStatus.PARTIALLY_RECEIVED || s == PoStatus.RECEIVED || s == PoStatus.CLOSED;
    }

    private BigDecimal receivedValue(PurchaseOrder p) {
        return p.getLines().stream()
                .map(l -> l.getUnitCost().multiply(BigDecimal.valueOf(l.getQuantityReceived())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal billedOn(UUID poId) {
        BigDecimal v = jdbc.queryForObject(
                "select coalesce(sum(subtotal),0) from supplier_bills where po_id = ? and status <> 'VOID'",
                BigDecimal.class, poId);
        return v == null ? BigDecimal.ZERO : v;
    }

    private SupplierBill lock(UUID id, Actor actor) {
        SupplierBill b = bills.lockById(id).orElseThrow(PayableService::notFound);
        // changes are made in a working branch only; "All branches" is for viewing
        if (!requireBranch(actor).equals(b.getBranchId())) {
            throw notFound();
        }
        return b;
    }

    private static UUID requireBranch(Actor actor) {
        if (actor.branchId() == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.branch_required");
        }
        return actor.branchId();
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "error.ap_not_found");
    }

    private void auditBill(SupplierBill b, String action, String summary, String reason,
                           Map<String, Object> before, Map<String, Object> after) {
        auditor.save(auditor.line("PURCHASING", action).entity("SUPPLIER_BILL", b.getId(), b.getNumber())
                .branch(b.getBranchId()).correlation(b.getId().toString()).outcome(AuditEvent.SUCCESS)
                .summary(summary).reason(reason).before(before).after(after));
    }

    private void publish(SupplierBill b) {
        outbox.publish(EventTopics.PURCHASING, b.getId().toString(), EventTypes.SUPPLIER_BILL_STATUS_CHANGED,
                new SupplierBillStatusChanged(b.getId(), b.getNumber(), b.getBranchId(), b.getSupplierId(),
                        b.getStatus().name(), b.getCurrency(), b.getTotal(), b.getAmountPaid(), b.getDueDate(),
                        Instant.now(clock)));
    }

    private void publishPayment(String type, SupplierBill b, SupplierPayment p) {
        outbox.publish(EventTopics.PURCHASING, b.getId().toString(), type,
                new SupplierPaymentEvent(p.getId(), p.getNumber(), b.getId(), b.getNumber(), b.getBranchId(),
                        b.getSupplierId(), b.getCurrency(), p.getAmount(), p.getMethod(), Instant.now(clock)));
    }
}
