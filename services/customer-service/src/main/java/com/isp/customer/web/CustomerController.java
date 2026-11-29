package com.isp.customer.web;

import com.isp.customer.service.CustomerService;
import com.isp.customer.web.Dtos.ActiveRequest;
import com.isp.customer.web.Dtos.CustomerDto;
import com.isp.customer.web.Dtos.CustomerRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customers")
@Tag(name = "Customers")
public class CustomerController {

    private final CustomerService service;

    public CustomerController(CustomerService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('CUSTOMER_VIEW')")
    @Operation(summary = "Search customers (name, company, email, phone, customer number)")
    public Page<CustomerDto> search(@RequestParam(required = false) String q,
                                    @RequestParam(required = false) Boolean active,
                                    @PageableDefault(size = 20, sort = "lastName") Pageable pageable) {
        return service.search(q, active, pageable).map(CustomerDto::from);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('CUSTOMER_VIEW')")
    public CustomerDto get(@PathVariable UUID id) {
        return CustomerDto.from(service.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CUSTOMER_MANAGE')")
    public CustomerDto create(@Valid @RequestBody CustomerRequest r) {
        return CustomerDto.from(service.create(r.toEntity()));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('CUSTOMER_MANAGE')")
    public CustomerDto update(@PathVariable UUID id, @Valid @RequestBody CustomerRequest r) {
        return CustomerDto.from(service.update(id, r.toEntity()));
    }

    @PatchMapping("/{id}/active")
    @PreAuthorize("hasAuthority('CUSTOMER_MANAGE')")
    @Operation(summary = "Activate or deactivate (customers with history are never deleted)")
    public CustomerDto setActive(@PathVariable UUID id, @RequestBody ActiveRequest r) {
        return CustomerDto.from(service.setActive(id, r.active()));
    }
}
