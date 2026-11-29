package com.isp.payment.web;

import com.isp.common.web.BusinessException;
import com.isp.payment.gateway.MockCardGateway;
import com.isp.payment.service.PaymentService;
import com.isp.payment.web.Dtos.DevCardResultRequest;
import com.isp.payment.web.Dtos.PaymentDto;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Only exists with the mock card gateway: simulates the customer finishing (or failing) a card payment. */
@RestController
@RequestMapping("/api/v1/payments")
@ConditionalOnProperty(name = "payments.card-gateway", havingValue = "mock", matchIfMissing = true)
@Tag(name = "Dev only (mock gateway)")
public class DevCardController {

    private final MockCardGateway gateway;
    private final PaymentService service;

    public DevCardController(MockCardGateway gateway, PaymentService service) {
        this.gateway = gateway;
        this.service = service;
    }

    @PostMapping("/{id}/dev/card-result")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "outcome SUCCEEDED or FAILED; funding credit or debit (default credit)")
    public PaymentDto result(@PathVariable UUID id, @Valid @RequestBody DevCardResultRequest r) {
        boolean ok;
        switch (r.outcome().toUpperCase()) {
            case "SUCCEEDED" -> ok = true;
            case "FAILED" -> ok = false;
            default -> throw new BusinessException(HttpStatus.BAD_REQUEST, "error.invalid_card_outcome");
        }
        var payment = service.get(id);
        gateway.setResult(payment.getCardIntentId(), ok, r.funding() == null ? "credit" : r.funding());
        return PaymentDto.from(service.syncCard(id));
    }
}
