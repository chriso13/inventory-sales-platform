package com.isp.product.messaging;

import com.isp.messaging.EventEnvelope;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.InboxService;
import com.isp.messaging.events.Contracts.SupplierEvent;
import com.isp.product.domain.Supplier;
import com.isp.product.repo.ProductRepository;
import com.isp.product.repo.SupplierRepository;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Suppliers are owned by purchasing-service. This keeps the local copy the product's supplier link points to.
 * (Per supplier the events arrive in order: they are keyed by the supplier id.)
 */
@Component
public class SupplierEventConsumer {

    static final String CONSUMER = "product-supplier-events";

    private final SupplierRepository suppliers;
    private final ProductRepository products;
    private final InboxService inbox;

    public SupplierEventConsumer(SupplierRepository suppliers, ProductRepository products, InboxService inbox) {
        this.suppliers = suppliers;
        this.products = products;
        this.inbox = inbox;
    }

    @KafkaListener(topics = EventTopics.PURCHASING, groupId = CONSUMER)
    @Transactional
    public void onMessage(String message) {
        EventEnvelope e = Events.parse(message);
        boolean upsert = EventTypes.SUPPLIER_UPSERTED.equals(e.type());
        boolean delete = EventTypes.SUPPLIER_DELETED.equals(e.type());
        if ((!upsert && !delete) || !inbox.markProcessed(e.eventId(), CONSUMER)) {
            return;
        }
        SupplierEvent s = e.payloadAs(SupplierEvent.class);
        if (delete) {
            // a supplier still linked to products stays (inactive) so the products keep their history
            if (products.existsBySupplier_Id(s.supplierId())) {
                suppliers.findById(s.supplierId()).ifPresent(x -> x.setActive(false));
            } else {
                suppliers.deleteById(s.supplierId());
            }
            return;
        }
        Supplier local = suppliers.findById(s.supplierId()).orElseGet(() -> {
            Supplier n = new Supplier();
            n.setId(s.supplierId());
            return n;
        });
        local.setName(s.name());
        local.setContactName(s.contactName());
        local.setEmail(s.email());
        local.setPhone(s.phone());
        local.setAddress(s.address());
        local.setActive(s.active());
        suppliers.save(local);
    }
}
