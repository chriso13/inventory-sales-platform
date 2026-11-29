package com.isp.inventory.service;

import com.isp.inventory.domain.MovementType;
import com.isp.inventory.domain.Reservation;
import com.isp.inventory.domain.ReservationLine;
import com.isp.inventory.domain.ReservationStatus;
import com.isp.inventory.domain.StockItem;
import com.isp.inventory.repo.ReservationRepository;
import com.isp.inventory.repo.StockItemRepository;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.CostedLine;
import com.isp.messaging.events.Contracts.Shortage;
import com.isp.messaging.events.Contracts.StockCommitFailed;
import com.isp.messaging.events.Contracts.StockCommitted;
import com.isp.messaging.events.Contracts.StockLine;
import com.isp.messaging.events.Contracts.StockReleased;
import com.isp.messaging.events.Contracts.StockReservationExpired;
import com.isp.messaging.events.Contracts.StockReservationFailed;
import com.isp.messaging.events.Contracts.StockReserved;
import com.isp.messaging.events.Contracts.StockReturned;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Participant of the sales saga: reserve -> commit (after payment) or release/expire (failure or timeout).
 * Every method is idempotent per sale and publishes its outcome through the outbox in the same transaction.
 */
@Service
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    private final StockItemRepository items;
    private final ReservationRepository reservations;
    private final StockLedger ledger;
    private final OutboxService outbox;
    private final Duration ttl;

    public ReservationService(StockItemRepository items, ReservationRepository reservations, StockLedger ledger,
                              OutboxService outbox,
                              @Value("${inventory.reservation.ttl-minutes:15}") long ttlMinutes) {
        this.items = items;
        this.reservations = reservations;
        this.ledger = ledger;
        this.outbox = outbox;
        this.ttl = Duration.ofMinutes(ttlMinutes);
    }

    @Transactional
    public void reserve(UUID saleId, UUID branchId, List<StockLine> lines) {
        if (reservations.existsBySaleId(saleId)) {
            return;                                           // duplicate command
        }
        Map<LineKey, Integer> wanted = new LinkedHashMap<>();  // merge duplicate (product, unit) lines
        for (StockLine l : lines) {
            wanted.merge(new LineKey(l.productId(), l.forCases()), l.quantity(), Integer::sum);
        }
        Map<UUID, StockItem> locked = items.lockAll(branchId, wanted.keySet().stream().map(LineKey::productId)
                        .distinct().toList()).stream()
                .collect(Collectors.toMap(StockItem::getProductId, Function.identity()));

        List<Shortage> shortages = new ArrayList<>();
        wanted.forEach((key, qty) -> {
            StockItem item = locked.get(key.productId());
            int available = item == null || !item.isActive() || !item.isAssigned() ? 0
                    : key.cases() ? (item.isWholesale() ? item.caseAvailable() : 0) : item.available();
            if (qty <= 0 || available < qty) {
                shortages.add(new Shortage(key.productId(), qty, available, key.unit()));
            }
        });
        if (!shortages.isEmpty()) {
            outbox.publish(EventTopics.INVENTORY, saleId.toString(), EventTypes.STOCK_RESERVATION_FAILED,
                    new StockReservationFailed(saleId, shortages));
            return;
        }

        Reservation r = new Reservation();
        r.setSaleId(saleId);
        r.setBranchId(branchId);
        r.setExpiresAt(Instant.now().plus(ttl));
        wanted.forEach((key, qty) -> {
            StockItem item = locked.get(key.productId());
            if (key.cases()) {
                item.setCaseReserved(item.getCaseReserved() + qty);
            } else {
                item.setReservedQuantity(item.getReservedQuantity() + qty);
            }
            r.getLines().add(new ReservationLine(key.productId(), qty, key.unit()));
        });
        reservations.save(r);
        outbox.publish(EventTopics.INVENTORY, saleId.toString(), EventTypes.STOCK_RESERVED,
                new StockReserved(saleId, r.getId()));
    }

    @Transactional
    public void commit(UUID saleId) {
        Reservation r = reservations.findBySaleId(saleId).orElse(null);
        if (r == null || r.getStatus() == ReservationStatus.RELEASED || r.getStatus() == ReservationStatus.EXPIRED) {
            String reason = r == null ? "RESERVATION_NOT_FOUND" : "RESERVATION_" + r.getStatus();
            outbox.publish(EventTopics.INVENTORY, saleId.toString(), EventTypes.STOCK_COMMIT_FAILED,
                    new StockCommitFailed(saleId, reason));
            return;
        }
        if (r.getStatus() == ReservationStatus.COMMITTED) {
            return;                                           // duplicate command
        }
        Map<UUID, StockItem> locked = lockFor(r);
        List<CostedLine> costed = new ArrayList<>();
        for (ReservationLine line : r.getLines()) {
            StockItem item = locked.get(line.getProductId());
            if (line.forCases()) {
                if (item == null || item.getCaseOnHand() < line.getQuantity()) {
                    throw new IllegalStateException("Reserved cases are missing for sale " + saleId);
                }
                item.setCaseReserved(Math.max(0, item.getCaseReserved() - line.getQuantity()));
                item.removeCases(line.getQuantity());
                ledger.record(item, MovementType.CASE_SALE, -line.getQuantity(), item.getCaseAverageCost(),
                        "sale:" + saleId, null, null);
                costed.add(new CostedLine(line.getProductId(), line.getQuantity(), item.getCaseAverageCost(), "CASE"));
                continue;
            }
            if (item == null || item.getQuantityOnHand() < line.getQuantity()) {
                throw new IllegalStateException("Reserved stock is missing for sale " + saleId);
            }
            item.setReservedQuantity(item.getReservedQuantity() - line.getQuantity());
            item.remove(line.getQuantity());
            ledger.record(item, MovementType.SALE, -line.getQuantity(), item.getAverageCost(),
                    "sale:" + saleId, null, null);
            costed.add(new CostedLine(line.getProductId(), line.getQuantity(), item.getAverageCost(), "UNIT"));
        }
        r.setStatus(ReservationStatus.COMMITTED);
        outbox.publish(EventTopics.INVENTORY, saleId.toString(), EventTypes.STOCK_COMMITTED,
                new StockCommitted(saleId, costed));
    }

    @Transactional
    public void release(UUID saleId) {
        reservations.findBySaleId(saleId).ifPresent(r -> {
            if (r.getStatus() != ReservationStatus.RESERVED) {
                return;
            }
            freeReservedQuantities(r);
            r.setStatus(ReservationStatus.RELEASED);
            outbox.publish(EventTopics.INVENTORY, saleId.toString(), EventTypes.STOCK_RELEASED,
                    new StockReleased(saleId));
        });
    }

    /** Called by the expiry job; each reservation is processed in its own transaction. */
    @Transactional
    public void expire(UUID reservationId) {
        reservations.findById(reservationId).ifPresent(r -> {
            if (r.getStatus() != ReservationStatus.RESERVED || r.getExpiresAt().isAfter(Instant.now())) {
                return;
            }
            freeReservedQuantities(r);
            r.setStatus(ReservationStatus.EXPIRED);
            log.info("Reservation for sale {} expired", r.getSaleId());
            outbox.publish(EventTopics.INVENTORY, r.getSaleId().toString(), EventTypes.STOCK_RESERVATION_EXPIRED,
                    new StockReservationExpired(r.getSaleId()));
        });
    }

    /** Refund of already delivered goods: stock re-enters at the current average cost. */
    @Transactional
    public void returnStock(UUID saleId, UUID branchId, UUID refundId, List<StockLine> lines) {
        Map<LineKey, Integer> returned = new LinkedHashMap<>();
        for (StockLine l : lines) {
            if (l.quantity() > 0) {
                returned.merge(new LineKey(l.productId(), l.forCases()), l.quantity(), Integer::sum);
            }
        }
        Map<UUID, StockItem> locked = items.lockAll(branchId, returned.keySet().stream().map(LineKey::productId)
                        .distinct().toList()).stream()
                .collect(Collectors.toMap(StockItem::getProductId, Function.identity()));
        returned.forEach((key, qty) -> {
            StockItem item = locked.get(key.productId());
            if (item == null) {
                return;
            }
            if (key.cases()) {
                item.restockCases(qty);
                ledger.record(item, MovementType.CASE_RETURN, qty, item.getCaseAverageCost(), "refund:" + refundId,
                        "Sale " + saleId, null);
            } else {
                item.restock(qty);
                ledger.record(item, MovementType.RETURN, qty, item.getAverageCost(), "refund:" + refundId,
                        "Sale " + saleId, null);
            }
        });
        outbox.publish(EventTopics.INVENTORY, saleId.toString(), EventTypes.STOCK_RETURNED,
                new StockReturned(saleId, refundId));
    }

    /** One reservation line: a product counted in cases or in single units. */
    private record LineKey(UUID productId, boolean cases) {
        String unit() {
            return cases ? "CASE" : "UNIT";
        }
    }

    private void freeReservedQuantities(Reservation r) {
        Map<UUID, StockItem> locked = lockFor(r);
        for (ReservationLine line : r.getLines()) {
            StockItem item = locked.get(line.getProductId());
            if (item != null && line.forCases()) {
                item.setCaseReserved(Math.max(0, item.getCaseReserved() - line.getQuantity()));
            } else if (item != null) {
                item.setReservedQuantity(Math.max(0, item.getReservedQuantity() - line.getQuantity()));
            }
        }
    }

    private Map<UUID, StockItem> lockFor(Reservation r) {
        List<UUID> ids = r.getLines().stream().map(ReservationLine::getProductId).distinct().toList();
        return items.lockAll(r.getBranchId(), ids).stream().collect(Collectors.toMap(StockItem::getProductId, Function.identity()));
    }
}
