package com.isp.sales.web;

import com.isp.common.web.BusinessException;
import com.isp.sales.service.SaleSagaService;
import com.isp.sales.web.Dtos.DevPaymentRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * TEMPORARY test helper until payment-service exists (Phase 5): simulates the payment events.
 * Only exists when sales.dev-endpoints.enabled=true (default in dev config). Never enable in production.
 */
@RestController
@RequestMapping("/api/v1/sales")
@ConditionalOnProperty(name = "sales.dev-endpoints.enabled", havingValue = "true")
@Tag(name = "Dev only")
public class DevPaymentController {

    private final SaleSagaService saga;

    public DevPaymentController(SaleSagaService saga) {
        this.saga = saga;
    }

    @PostMapping("/{id}/dev/payment")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "outcome = PAID (cash/card), AWAITING_CLEARANCE (check accepted) or CLEARED (check cleared)")
    public void simulate(@PathVariable UUID id, @Valid @RequestBody DevPaymentRequest request) {
        switch (request.outcome().toUpperCase()) {
            case "PAID", "CLEARED" -> saga.onPaymentCompleted(id);
            case "AWAITING_CLEARANCE" -> saga.onPaymentAwaitingClearance(id);
            default -> throw new BusinessException(HttpStatus.BAD_REQUEST, "error.invalid_outcome");
        }
    }
}
