package com.isp.customer.web;

import com.isp.customer.repo.CustomerRepository;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Service-to-service only (X-Internal-Key): credit-service copies the customers that were created before it existed
 * (their events may be gone from Kafka). Name and email only; no address, notes or purchase totals.
 */
@RestController
@RequestMapping("/internal/customers")
@Hidden
public class InternalCustomerController {

    public record Row(UUID customerId, String customerNumber, String displayName, String email, boolean active) { }

    private final CustomerRepository customers;

    InternalCustomerController(CustomerRepository customers) {
        this.customers = customers;
    }

    @GetMapping
    public List<Row> all() {
        return customers.findAll().stream()
                .map(c -> new Row(c.getId(), c.getCustomerNumber(), c.displayName(), c.getEmail(), c.isActive()))
                .toList();
    }
}
