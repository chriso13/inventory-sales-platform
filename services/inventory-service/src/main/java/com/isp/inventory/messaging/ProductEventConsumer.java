package com.isp.inventory.messaging;

import com.isp.inventory.domain.StockItem;
import com.isp.inventory.repo.StockItemRepository;
import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.ProductBranchAssigned;
import com.isp.messaging.events.Contracts.ProductBranchUnassigned;
import com.isp.messaging.events.Contracts.ProductSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps a local copy of the product data inventory needs (sku, name, active). No shared database.
 * A stock row exists per branch and is created when the product is assigned to that branch.
 */
@Component
public class ProductEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(ProductEventConsumer.class);
    static final String CONSUMER = "inventory-product-events";

    private final StockItemRepository items;
    private final InboxService inbox;

    public ProductEventConsumer(StockItemRepository items, InboxService inbox) {
        this.items = items;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.PRODUCT, groupId = CONSUMER)
    @Transactional
    public void onMessage(String message) {
        EventEnvelope event = Events.parse(message);
        switch (event.type()) {
            case EventTypes.PRODUCT_CREATED, EventTypes.PRODUCT_UPDATED, EventTypes.PRODUCT_DELETED,
                 EventTypes.PRODUCT_BRANCH_ASSIGNED, EventTypes.PRODUCT_BRANCH_UNASSIGNED -> handle(event);
            default -> log.debug("Ignoring event type {}", event.type());
        }
    }

    private void handle(EventEnvelope event) {
        if (!inbox.markProcessed(event.eventId(), CONSUMER)) {
            return;                                           // already processed (redelivery)
        }
        switch (event.type()) {
            case EventTypes.PRODUCT_CREATED, EventTypes.PRODUCT_UPDATED -> {
                ProductSnapshot p = event.payloadAs(ProductSnapshot.class);
                items.findByProductId(p.productId()).forEach(i -> copy(i, p));
            }
            case EventTypes.PRODUCT_DELETED -> {
                ProductSnapshot p = event.payloadAs(ProductSnapshot.class);
                items.findByProductId(p.productId()).forEach(i -> i.setActive(false));
            }
            case EventTypes.PRODUCT_BRANCH_ASSIGNED -> {
                ProductBranchAssigned a = event.payloadAs(ProductBranchAssigned.class);
                ProductSnapshot p = a.product();
                StockItem item = items.findByBranchIdAndProductId(a.branchId(), a.productId())
                        .orElseGet(() -> new StockItem(a.branchId(), a.productId(), p.sku(), p.name(), p.active()));
                copy(item, p);
                item.setAssigned(true);
                items.save(item);
            }
            case EventTypes.PRODUCT_BRANCH_UNASSIGNED -> {
                ProductBranchUnassigned u = event.payloadAs(ProductBranchUnassigned.class);
                items.findByBranchIdAndProductId(u.branchId(), u.productId()).ifPresent(i -> i.setAssigned(false));
            }
            default -> { }
        }
    }

    private static void copy(StockItem item, ProductSnapshot p) {
        item.setSku(p.sku());
        item.setProductName(p.name());
        item.setActive(p.active());
        item.setProductType(p.productType() == null ? "RETAIL" : p.productType());
        item.setUnitsPerCase("WHOLESALE".equals(p.productType()) ? p.unitsPerCase() : null);
    }
}
