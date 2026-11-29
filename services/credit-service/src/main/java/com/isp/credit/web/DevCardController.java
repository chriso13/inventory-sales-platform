package com.isp.credit.web;

import com.isp.common.web.BusinessException;
import com.isp.credit.service.CreditPaymentService;
import com.isp.credit.web.Dtos.CardResultRequest;
import com.isp.credit.web.Dtos.PaymentDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Only exists with the mock card gateway: simulates the card processor confirming or declining a repayment. */
@RestController
@RequestMapping("/api/v1/credits")
@ConditionalOnProperty(name = "credit.card-gateway", havingValue = "mock", matchIfMissing = true)
@Tag(name = "Dev only (mock gateway)")
public class DevCardController {

    private final CreditPaymentService payments;

    public DevCardController(CreditPaymentService payments) {
        this.payments = payments;
    }

    @PostMapping("/payments/{id}/card-result")
    @PreAuthorize("hasAuthority('CREDIT_MANAGE')")
    @Operation(summary = "outcome SUCCEEDED or FAILED")
    public PaymentDto result(@PathVariable UUID id, @Valid @RequestBody CardResultRequest r,
                             @AuthenticationPrincipal Jwt jwt) {
        boolean ok;
        switch (r.outcome().toUpperCase()) {
            case "SUCCEEDED" -> ok = true;
            case "FAILED" -> ok = false;
            default -> throw new BusinessException(HttpStatus.BAD_REQUEST, "error.invalid_card_outcome");
        }
        return PaymentDto.from(payments.settleCard(id, ok, r.reason(), CreditAccountController.actor(jwt)));
    }
}
