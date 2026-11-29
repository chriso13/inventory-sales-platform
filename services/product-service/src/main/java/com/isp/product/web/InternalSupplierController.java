package com.isp.product.web;

import com.isp.messaging.events.Contracts.SupplierEvent;
import com.isp.product.repo.SupplierRepository;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** Service-to-service only: purchasing-service copies the suppliers that used to live here (one time). */
@RestController
@RequestMapping("/internal/suppliers")
@Hidden
public class InternalSupplierController {

    private final SupplierRepository suppliers;

    public InternalSupplierController(SupplierRepository suppliers) {
        this.suppliers = suppliers;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<SupplierEvent> list() {
        return suppliers.findAll(Sort.by("name")).stream()
                .map(s -> new SupplierEvent(s.getId(), s.getName(), s.getContactName(), s.getEmail(), s.getPhone(),
                        s.getAddress(), s.isActive(), Instant.now())).toList();
    }
}
