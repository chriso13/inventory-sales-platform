package com.isp.inventory.service;

import com.isp.common.web.BusinessException;
import com.isp.inventory.domain.MovementType;
import com.isp.inventory.domain.StockConversion;
import com.isp.inventory.domain.StockItem;
import com.isp.inventory.repo.StockConversionRepository;
import com.isp.inventory.repo.StockItemRepository;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.AuditRecorded;
import com.isp.messaging.events.Contracts.StockConverted;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.Year;
import java.util.Locale;
import java.util.UUID;

/**
 * Wholesale-to-retail conversion: cases leave the wholesale balance and single units enter the retail balance.
 *
 * Both balances live in the SAME row of this service's database, so one local ACID transaction makes the two updates
 * succeed or fail together (no distributed saga is needed inside inventory). Concurrent requests are serialised by the
 * row lock, and the client's idempotency key makes a repeated request (double click, retry after a timeout) return the
 * first result instead of converting again. The result is published through the transactional outbox (StockConverted,
 * StockMovementRecorded, audit.recorded) in the same transaction, so other services only ever see committed conversions.
 *
 * Money and stock value do not change: the cases leave at their average cost and the units enter at that cost / units
 * per case. No sale, purchase or revenue is created.
 */
@Service
public class ConversionService {

    private static final int MAX_CASES = 1_000_000;

    private final StockItemRepository items;
    private final StockConversionRepository conversions;
    private final StockLedger ledger;
    private final OutboxService outbox;
    private final JdbcTemplate jdbc;

    public ConversionService(StockItemRepository items, StockConversionRepository conversions, StockLedger ledger,
                             OutboxService outbox, JdbcTemplate jdbc) {
        this.items = items;
        this.conversions = conversions;
        this.ledger = ledger;
        this.outbox = outbox;
        this.jdbc = jdbc;
    }

    public record Result(StockConversion conversion, boolean replayed) { }

    @Transactional
    public Result convert(UUID branchId, UUID productId, int cases, String idempotencyKey, String notes, String user) {
        if (cases <= 0 || cases > MAX_CASES) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.conversion_cases_invalid");
        }
        String key = idempotencyKey == null ? "" : idempotencyKey.trim();
        if (key.length() < 8 || key.length() > 100) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.idempotency_key_required");
        }
        // Row lock first: two simultaneous requests for the same product (or with the same key) are processed one after the other.
        StockItem item = items.lockById(branchId, productId).filter(StockItem::isAssigned)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.stock_item_not_found"));

        var existing = conversions.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            StockConversion c = existing.get();
            if (!c.getBranchId().equals(branchId) || !c.getProductId().equals(productId)) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.idempotency_key_reused");
            }
            return new Result(c, true);                      // the same request again: answer with the first result
        }

        if (!item.isActive()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.product_inactive");
        }
        if (!item.isWholesale()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.not_wholesale");
        }
        if (item.caseAvailable() < cases) {                // cases held for unpaid sales cannot be converted
            throw new BusinessException(HttpStatus.CONFLICT, "error.insufficient_cases", item.caseAvailable());
        }
        int perCase = item.getUnitsPerCase();
        int units;
        int retailAfter;
        try {
            units = Math.multiplyExact(cases, perCase);
            retailAfter = Math.addExact(item.getQuantityOnHand(), units);
        } catch (ArithmeticException e) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.conversion_cases_invalid");
        }

        int wholesaleBefore = item.getCaseOnHand();
        int retailBefore = item.getQuantityOnHand();
        BigDecimal caseCost = item.getCaseAverageCost();
        BigDecimal unitCost = caseCost.divide(BigDecimal.valueOf(perCase), 4, RoundingMode.HALF_UP);

        long n = jdbc.queryForObject("select nextval('conversion_number_seq')", Long.class);
        String number = String.format("CV-%d-%06d", Year.now().getValue(), n);
        String cleanNotes = notes == null || notes.isBlank() ? null : notes.trim();

        item.removeCases(cases);                             // wholesale balance down ...
        item.receive(units, unitCost);                       // ... and retail balance up, same transaction
        StockConversion c = conversions.saveAndFlush(new StockConversion(number, item, cases, perCase, units,
                wholesaleBefore, retailBefore, caseCost, unitCost, key, cleanNotes, user));

        ledger.record(item, MovementType.CONVERSION_OUT, -cases, caseCost, number,
                cases + " case(s) converted to retail units", user);
        ledger.record(item, MovementType.CONVERSION_IN, units, unitCost, number,
                cases + " x " + perCase + " units from wholesale", user);

        outbox.publish(EventTopics.INVENTORY, branchId + ":" + productId, EventTypes.STOCK_CONVERTED,
                new StockConverted(c.getId(), number, branchId, productId, item.getSku(), item.getProductName(), cases,
                        perCase, units, wholesaleBefore, c.getWholesaleAfter(), retailBefore, retailAfter, unitCost,
                        user, c.getCreatedAt()));
        outbox.publish(EventTopics.AUDIT, branchId + ":" + productId, EventTypes.AUDIT_RECORDED,
                new AuditRecorded("inventory-service", "STOCK_CONVERTED", "StockConversion", c.getId().toString(), user,
                        branchId, String.format(Locale.ROOT, "%s: %d case(s) x %d = %d unit(s) of %s; wholesale %d -> %d, retail %d -> %d",
                        number, cases, perCase, units, item.getSku(), wholesaleBefore, c.getWholesaleAfter(), retailBefore,
                        retailAfter), Instant.now()));
        return new Result(c, false);
    }

    @Transactional(readOnly = true)
    public Page<StockConversion> history(UUID branchId, UUID productId, String user, String q, Instant from, Instant to,
                                         Pageable pageable) {
        Instant f = from == null ? Instant.EPOCH : from;
        Instant t = to == null ? Instant.now().plusSeconds(86400) : to;
        return conversions.search(branchId, productId, lower(user), lower(q), f, t, pageable);
    }

    private static String lower(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }
}
