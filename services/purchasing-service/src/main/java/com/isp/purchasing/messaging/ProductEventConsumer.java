package com.isp.purchasing.messaging;

import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.ProductBranchAssigned;
import com.isp.messaging.events.Contracts.ProductBranchUnassigned;
import com.isp.messaging.events.Contracts.ProductSnapshot;
import com.isp.purchasing.domain.ProductBranchInfo;
import com.isp.purchasing.domain.ProductBranchInfoId;
import com.isp.purchasing.domain.ProductInfo;
import com.isp.purchasing.repo.ProductBranchInfoRepository;
import com.isp.purchasing.repo.ProductInfoRepository;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** Local copy of the products and of which branch carries them: purchase orders only list those. */
@Component
public class ProductEventConsumer {

    static final String CONSUMER = "purchasing-product-events";

    private final ProductInfoRepository products;
    private final ProductBranchInfoRepository productBranches;
    private final InboxService inbox;

    public ProductEventConsumer(ProductInfoRepository products, ProductBranchInfoRepository productBranches,
                                InboxService inbox) {
        this.products = products;
        this.productBranches = productBranches;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.PRODUCT, groupId = CONSUMER)
    @Transactional
    public void onMessage(String message) {
        EventEnvelope e = Events.parse(message);
        String t = e.type();
        boolean known = EventTypes.PRODUCT_CREATED.equals(t) || EventTypes.PRODUCT_UPDATED.equals(t)
                || EventTypes.PRODUCT_DELETED.equals(t) || EventTypes.PRODUCT_BRANCH_ASSIGNED.equals(t)
                || EventTypes.PRODUCT_BRANCH_UNASSIGNED.equals(t);
        if (!known || !inbox.markProcessed(e.eventId(), CONSUMER)) {
            return;
        }
        switch (t) {
            case EventTypes.PRODUCT_BRANCH_ASSIGNED -> {
                ProductBranchAssigned a = e.payloadAs(ProductBranchAssigned.class);
                copy(a.product(), false);
                ProductBranchInfo here = productBranches.findById(new ProductBranchInfoId(a.productId(), a.branchId()))
                        .orElseGet(() -> new ProductBranchInfo(a.productId(), a.branchId()));
                here.setActive(true);
                here.setUpdatedAt(Instant.now());
                productBranches.save(here);
            }
            case EventTypes.PRODUCT_BRANCH_UNASSIGNED -> {
                ProductBranchUnassigned u = e.payloadAs(ProductBranchUnassigned.class);
                productBranches.findById(new ProductBranchInfoId(u.productId(), u.branchId())).ifPresent(b -> {
                    b.setActive(false);
                    b.setUpdatedAt(Instant.now());
                });
            }
            default -> copy(e.payloadAs(ProductSnapshot.class), EventTypes.PRODUCT_DELETED.equals(t));
        }
    }

    private void copy(ProductSnapshot p, boolean deleted) {
        ProductInfo info = products.findById(p.productId()).orElseGet(() -> new ProductInfo(p.productId()));
        info.setSku(p.sku());
        info.setName(p.name());
        info.setPurchasePrice(p.purchasePrice());
        info.setActive(p.active() && !deleted);
        info.setUpdatedAt(Instant.now());
        products.save(info);
    }
}
