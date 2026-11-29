package com.isp.inventory.service;

import com.isp.common.web.BusinessException;
import com.isp.inventory.domain.MovementType;
import com.isp.inventory.domain.StockItem;
import com.isp.inventory.domain.StockTransfer;
import com.isp.inventory.domain.TransferLine;
import com.isp.inventory.domain.TransferStatus;
import com.isp.inventory.repo.StockItemRepository;
import com.isp.inventory.repo.StockTransferRepository;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.inventory.audit.Auditor;
import com.isp.messaging.OutboxService;
import com.isp.messaging.audit.AuditEvent;
import com.isp.messaging.events.Contracts.StockLine;
import com.isp.messaging.events.Contracts.StockTransferStatusChanged;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.Year;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Stock transfers between branches. The sender requests, the sending branch's manager approves (stock leaves the
 * sender and is "in transit"), the receiving branch confirms (stock enters the receiver). Stock is never in two
 * branches at once and never lost silently: a shortage on receipt is recorded on the line.
 */
@Service
public class TransferService {

    private final StockTransferRepository transfers;
    private final StockItemRepository items;
    private final StockLedger ledger;
    private final OutboxService outbox;
    private final Auditor auditor;
    private final BranchClient branches;
    private final JdbcTemplate jdbc;

    public TransferService(StockTransferRepository transfers, StockItemRepository items, StockLedger ledger,
                           OutboxService outbox, BranchClient branches, JdbcTemplate jdbc,
                           Auditor auditor) {
        this.transfers = transfers;
        this.items = items;
        this.ledger = ledger;
        this.outbox = outbox;
        this.auditor = auditor;
        this.branches = branches;
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------ reads
    /** branchFilter null = head office, every transfer; otherwise transfers leaving or arriving in that branch. */
    @Transactional(readOnly = true)
    public Page<StockTransfer> search(UUID branchFilter, TransferStatus status, Pageable pageable) {
        Specification<StockTransfer> spec = (r, q, cb) -> cb.conjunction();
        if (branchFilter != null) {
            spec = spec.and((r, q, cb) -> cb.or(cb.equal(r.get("fromBranchId"), branchFilter),
                    cb.equal(r.get("toBranchId"), branchFilter)));
        }
        if (status != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("status"), status));
        }
        return transfers.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public StockTransfer get(UUID id, UUID branchFilter) {
        return transfers.findById(id)
                .filter(t -> branchFilter == null || branchFilter.equals(t.getFromBranchId())
                        || branchFilter.equals(t.getToBranchId()))
                .orElseThrow(this::notFound);
    }

    // ------------------------------------------------------------ workflow
    @Transactional
    public StockTransfer request(UUID fromBranch, UUID toBranch, String notes, List<StockLine> lines, String user) {
        if (fromBranch.equals(toBranch)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.transfer_same_branch");
        }
        branches.requireActive(toBranch);
        Map<UUID, Integer> wanted = merge(lines);
        StockTransfer t = new StockTransfer();
        t.setFromBranchId(fromBranch);
        t.setToBranchId(toBranch);
        t.setNotes(blankToNull(notes));
        t.setRequestedBy(user);
        for (Map.Entry<UUID, Integer> e : wanted.entrySet()) {
            StockItem item = items.findByBranchIdAndProductId(fromBranch, e.getKey()).filter(StockItem::isAssigned)
                    .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.stock_item_not_found"));
            if (item.available() < e.getValue()) {          // checked again at approval, when the stock actually leaves
                throw new BusinessException(HttpStatus.CONFLICT, "error.insufficient_stock", item.available());
            }
            t.getLines().add(new TransferLine(item.getProductId(), item.getSku(), item.getProductName(), e.getValue()));
        }
        long n = jdbc.queryForObject("select nextval('transfer_number_seq')", Long.class);
        t.setNumber(String.format("T-%d-%06d", Year.now().getValue(), n));
        transfers.saveAndFlush(t);
        publish(t);
        audit(t, "TRANSFER_REQUESTED", "Transfer " + t.getNumber() + " requested", null, fromBranch, null);
        return t;
    }

    /** Sending branch's manager: the stock leaves the sender now (in transit). */
    @Transactional
    public StockTransfer approve(UUID id, UUID senderBranch, String user) {
        StockTransfer t = locked(id);
        requireSender(t, senderBranch);
        requireStatus(t, TransferStatus.REQUESTED);
        Map<UUID, StockItem> rows = lockRows(senderBranch, t);
        for (TransferLine l : t.getLines()) {
            StockItem item = rows.get(l.getProductId());
            if (item == null || item.available() < l.getQuantity()) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.insufficient_stock",
                        item == null ? 0 : item.available());
            }
        }
        for (TransferLine l : t.getLines()) {
            StockItem item = rows.get(l.getProductId());
            l.setUnitCost(item.getAverageCost());
            item.remove(l.getQuantity());
            ledger.record(item, MovementType.TRANSFER_OUT, -l.getQuantity(), item.getAverageCost(),
                    "transfer:" + t.getNumber(), null, user);
        }
        t.setStatus(TransferStatus.APPROVED);
        t.setApprovedBy(user);
        t.setApprovedAt(Instant.now());
        publish(t);
        audit(t, "TRANSFER_APPROVED", "Transfer " + t.getNumber() + " approved, stock left the sending branch", null,
                senderBranch, Auditor.map("status", "REQUESTED"));
        return t;
    }

    @Transactional
    public StockTransfer reject(UUID id, UUID senderBranch, String reason, String user) {
        StockTransfer t = locked(id);
        requireSender(t, senderBranch);
        requireStatus(t, TransferStatus.REQUESTED);
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.transfer_reason_required");
        }
        t.setStatus(TransferStatus.REJECTED);
        t.setRejectReason(reason.trim());
        t.setApprovedBy(user);
        t.setApprovedAt(Instant.now());
        publish(t);
        audit(t, "TRANSFER_REJECTED", "Transfer " + t.getNumber() + " rejected", reason.trim(), senderBranch,
                Auditor.map("status", "REQUESTED"));
        return t;
    }

    @Transactional
    public StockTransfer cancel(UUID id, UUID senderBranch) {
        StockTransfer t = locked(id);
        requireSender(t, senderBranch);
        requireStatus(t, TransferStatus.REQUESTED);
        t.setStatus(TransferStatus.CANCELLED);
        publish(t);
        audit(t, "TRANSFER_CANCELLED", "Transfer " + t.getNumber() + " cancelled", null, senderBranch,
                Auditor.map("status", "REQUESTED"));
        return t;
    }

    /**
     * Receiving branch confirms. received maps product to the quantity that actually arrived; missing = all of it.
     * A shortage is recorded on the line (the missing units are not returned to the sender).
     */
    @Transactional
    public StockTransfer receive(UUID id, UUID receiverBranch, Map<UUID, Integer> received, String user) {
        StockTransfer t = locked(id);
        if (!receiverBranch.equals(t.getToBranchId())) {
            throw notFound();
        }
        requireStatus(t, TransferStatus.APPROVED);
        Map<UUID, StockItem> rows = lockRows(receiverBranch, t);
        for (TransferLine l : t.getLines()) {
            int qty = received == null ? l.getQuantity() : received.getOrDefault(l.getProductId(), l.getQuantity());
            if (qty < 0 || qty > l.getQuantity()) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.transfer_received_invalid");
            }
            StockItem row = rows.get(l.getProductId());
            if (qty > 0 && (row == null || !row.isAssigned())) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.transfer_product_not_in_branch", l.getSku());
            }
        }
        for (TransferLine l : t.getLines()) {
            int qty = received == null ? l.getQuantity() : received.getOrDefault(l.getProductId(), l.getQuantity());
            l.setReceivedQuantity(qty);
            if (qty > 0) {
                StockItem item = rows.get(l.getProductId());
                item.receive(qty, l.getUnitCost());
                ledger.record(item, MovementType.TRANSFER_IN, qty, l.getUnitCost(), "transfer:" + t.getNumber(),
                        qty < l.getQuantity() ? "Received " + qty + " of " + l.getQuantity() : null, user);
            }
        }
        t.setStatus(TransferStatus.RECEIVED);
        t.setReceivedBy(user);
        t.setReceivedAt(Instant.now());
        publish(t);
        int sent = t.getLines().stream().mapToInt(TransferLine::getQuantity).sum();
        int got = t.getLines().stream().mapToInt(TransferLine::getReceivedQuantity).sum();
        auditor.save(auditor.line("INVENTORY", "TRANSFER_RECEIVED").entity("TRANSFER", t.getId(), t.getNumber())
                .branch(receiverBranch).correlation(t.getId().toString())
                .outcome(got < sent ? AuditEvent.FAILURE : AuditEvent.SUCCESS)
                .summary("Transfer " + t.getNumber() + " received: " + got + " of " + sent + " units")
                .reason(got < sent ? "Shortage of " + (sent - got) + " units on arrival" : null)
                .before(Auditor.map("status", "APPROVED")).after(Auditor.map("status", "RECEIVED", "sent", sent, "received", got)));
        return t;
    }

    // ------------------------------------------------------------ helpers
    private StockTransfer locked(UUID id) {
        return transfers.lockById(id).orElseThrow(this::notFound);
    }

    private Map<UUID, StockItem> lockRows(UUID branchId, StockTransfer t) {
        List<UUID> ids = t.getLines().stream().map(TransferLine::getProductId).toList();
        return items.lockAll(branchId, ids).stream()
                .collect(Collectors.toMap(StockItem::getProductId, Function.identity()));
    }

    private void requireSender(StockTransfer t, UUID branchId) {
        if (!branchId.equals(t.getFromBranchId())) {
            throw notFound();
        }
    }

    private static void requireStatus(StockTransfer t, TransferStatus expected) {
        if (t.getStatus() != expected) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.transfer_state", t.getStatus().name());
        }
    }

    private static Map<UUID, Integer> merge(List<StockLine> lines) {
        Map<UUID, Integer> wanted = new LinkedHashMap<>();
        for (StockLine l : lines) {
            if (l.quantity() <= 0) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.invalid_quantity");
            }
            wanted.merge(l.productId(), l.quantity(), Integer::sum);
        }
        return wanted;
    }

    private void publish(StockTransfer t) {
        outbox.publish(EventTopics.INVENTORY, t.getId().toString(), EventTypes.STOCK_TRANSFER_STATUS_CHANGED,
                new StockTransferStatusChanged(t.getId(), t.getNumber(), t.getFromBranchId(), t.getToBranchId(),
                        t.getStatus().name()));
    }

    private void audit(StockTransfer t, String action, String summary, String reason, UUID branch,
                       java.util.Map<String, Object> before) {
        auditor.save(auditor.line("INVENTORY", action).entity("TRANSFER", t.getId(), t.getNumber())
                .branch(branch).correlation(t.getId().toString()).outcome(AuditEvent.SUCCESS).summary(summary)
                .reason(reason).before(before).after(Auditor.map("status", t.getStatus().name(),
                        "from", t.getFromBranchId(), "to", t.getToBranchId(), "lines", t.getLines().size())));
    }

    private BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "error.transfer_not_found");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
