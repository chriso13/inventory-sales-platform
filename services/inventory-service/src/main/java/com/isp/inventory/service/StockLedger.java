package com.isp.inventory.service;

import com.isp.inventory.domain.MovementType;
import com.isp.inventory.domain.StockItem;
import com.isp.inventory.domain.StockMovement;
import com.isp.inventory.repo.StockMovementRepository;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.LowStockDetected;
import com.isp.messaging.events.Contracts.StockMovementRecorded;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** Single place that writes ledger entries and raises low-stock alerts. Must run inside the caller's transaction. */
@Component
public class StockLedger {

    private final StockMovementRepository movements;
    private final OutboxService outbox;

    public StockLedger(StockMovementRepository movements, OutboxService outbox) {
        this.movements = movements;
        this.outbox = outbox;
    }

    public StockMovement record(StockItem item, MovementType type, int quantityDelta, BigDecimal unitCost,
                                String reference, String reason, String performedBy) {
        StockMovement m = movements.save(new StockMovement(item, type, quantityDelta, unitCost, reference, reason,
                performedBy));
        outbox.publish(EventTopics.INVENTORY, item.getBranchId() + ":" + item.getProductId(), EventTypes.STOCK_MOVEMENT_RECORDED,
                new StockMovementRecorded(m.getId(), item.getProductId(), item.getSku(), type.name(), quantityDelta,
                        unitCost, m.getBalanceAfter(), m.getCreatedAt(), item.getBranchId()));
        checkLowStock(item);
        return m;
    }

    /**
     * One alert each time stock falls to or below the minimum level; re-armed when it rises above it again.
     * A minimum of 0 disables alerts for the product.
     */
    public void checkLowStock(StockItem item) {
        boolean low = item.getMinStockLevel() > 0 && item.getQuantityOnHand() <= item.getMinStockLevel();
        if (low && !item.isLowStockAlerted()) {
            item.setLowStockAlerted(true);
            outbox.publish(EventTopics.INVENTORY, item.getBranchId() + ":" + item.getProductId(), EventTypes.LOW_STOCK_DETECTED,
                    new LowStockDetected(item.getProductId(), item.getSku(), item.getProductName(),
                            item.getQuantityOnHand(), item.getMinStockLevel(), item.getBranchId()));
        } else if (!low && item.isLowStockAlerted()) {
            item.setLowStockAlerted(false);
        }
    }
}
