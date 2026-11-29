package com.isp.credit.service;

import com.isp.credit.domain.CustomerRef;
import com.isp.credit.repo.CustomerRefRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Customers normally arrive through customer.events. Customers created before this service existed (or older than
 * the Kafka retention) are fetched once from customer-service so they can be given a credit account too.
 */
@Component
public class CustomerDirectory {

    private static final Logger log = LoggerFactory.getLogger(CustomerDirectory.class);

    record Row(UUID customerId, String customerNumber, String displayName, String email, boolean active) { }

    private final CustomerRefRepository refs;
    private final RestClient client;

    public CustomerDirectory(CustomerRefRepository refs, RestClient internalRestClient) {
        this.refs = refs;
        this.client = internalRestClient;
    }

    public Optional<CustomerRef> find(UUID customerId) {
        Optional<CustomerRef> known = refs.findById(customerId);
        if (known.isPresent()) {
            return known;
        }
        refreshFromCustomerService();
        return refs.findById(customerId);
    }

    /** Runs a few seconds after start-up, in the background: customer-service may still be starting. */
    @EventListener(ApplicationReadyEvent.class)
    public void backfillOnStart() {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(15_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            refreshFromCustomerService();
        }, "customer-backfill");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void refreshFromCustomerService() {
        try {
            List<Row> rows = client.get().uri("http://customer-service/internal/customers")
                    .retrieve().body(new ParameterizedTypeReference<List<Row>>() { });
            if (rows == null) {
                return;
            }
            int added = 0;
            for (Row r : rows) {
                if (!refs.existsById(r.customerId())) {
                    CustomerRef c = new CustomerRef();
                    c.setCustomerId(r.customerId());
                    c.setCustomerNumber(r.customerNumber());
                    c.setDisplayName(r.displayName());
                    c.setEmail(r.email());
                    c.setActive(r.active());
                    refs.save(c);
                    added++;
                }
            }
            if (added > 0) {
                log.info("{} customer(s) copied from customer-service", added);
            }
        } catch (Exception e) {
            log.warn("Could not read customers from customer-service: {}", e.toString());
        }
    }
}
