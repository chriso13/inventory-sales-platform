package com.isp.purchasing.service;

import com.isp.messaging.events.Contracts.SupplierEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;

/**
 * Phase 14: suppliers used to live in product-service. On start, when this service has none, it copies them once
 * (same ids). Safe to repeat: suppliers already here are skipped. If product-service is not up yet, a later start
 * (or the next run of this method) does it.
 */
@Component
public class SupplierImporter {

    private static final Logger log = LoggerFactory.getLogger(SupplierImporter.class);

    private final SupplierService suppliers;
    private final RestClient client;

    public SupplierImporter(SupplierService suppliers, RestClient internalRestClient) {
        this.suppliers = suppliers;
        this.client = internalRestClient;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        Thread t = new Thread(this::run, "supplier-import");
        t.setDaemon(true);
        t.start();
    }

    void run() {
        for (int attempt = 1; attempt <= 12; attempt++) {
            try {
                List<SupplierEvent> existing = client.get().uri("http://product-service/internal/suppliers")
                        .retrieve().body(new ParameterizedTypeReference<List<SupplierEvent>>() { });
                int n = existing == null ? 0 : suppliers.importExisting(existing);
                log.info("Supplier import: {} supplier(s) copied from product-service", n);
                return;
            } catch (Exception e) {
                log.info("Supplier import: product-service not reachable yet ({}), attempt {}", e.getMessage(), attempt);
                try {
                    Thread.sleep(15_000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }
}
