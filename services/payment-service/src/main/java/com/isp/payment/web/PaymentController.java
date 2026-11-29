package com.isp.payment.web;

import com.isp.common.security.BranchScope;
import com.isp.payment.service.PaymentService;
import com.isp.payment.service.PaymentService.PaymentResult;
import com.isp.payment.web.Dtos.AccountDto;
import com.isp.payment.web.Dtos.BounceRequest;
import com.isp.payment.web.Dtos.CreatePaymentRequest;
import com.isp.payment.web.Dtos.PaymentDto;
import com.isp.payment.web.Dtos.RefundDto;
import com.isp.payment.web.Dtos.RefundRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments")
public class PaymentController {

    private final PaymentService service;
    private final String publishableKey;

    public PaymentController(PaymentService service,
                             @Value("${payments.stripe.publishable-key:}") String publishableKey) {
        this.service = service;
        this.publishableKey = publishableKey;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PAYMENT_PROCESS')")
    @Operation(summary = "Take a payment (CASH, CHECK, CREDIT_CARD or DEBIT_CARD) toward a sale. "
            + "Cards return a clientSecret for Stripe.js; the result arrives by webhook or POST /{id}/sync. "
            + "Split payment: call once per method with its own amount.")
    public PaymentDto create(@Valid @RequestBody CreatePaymentRequest r,
                             @RequestHeader(value = "Idempotency-Key", required = false) String key,
                             @AuthenticationPrincipal Jwt jwt) {
        service.assertSaleInBranch(r.saleId(), BranchScope.of(jwt).require());
        String name = jwt.getClaimAsString("name");
        PaymentResult res = service.create(r.saleId(), r.method(), r.amount(), r.cashTendered(), r.checkNumber(),
                r.checkBank(), r.checkPayer(), key == null ? null : (key.length() > 100 ? key.substring(0, 100) : key),
                jwt.getSubject(), name != null ? name : jwt.getClaimAsString("username"));
        return PaymentDto.from(res.payment(), res.clientSecret(), res.clientSecret() == null ? null : publishableKey);
    }

    @GetMapping("/sale/{saleId}")
    @PreAuthorize("hasAuthority('PAYMENT_VIEW')")
    @Operation(summary = "What the sale owes, what was received, and every payment and refund")
    public AccountDto forSale(@PathVariable UUID saleId, @AuthenticationPrincipal Jwt jwt) {
        service.assertSaleInBranch(saleId, BranchScope.of(jwt).filter());
        return AccountDto.from(service.accountView(saleId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PAYMENT_VIEW')")
    public PaymentDto get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.assertPaymentInBranch(id, BranchScope.of(jwt).filter());
        return PaymentDto.from(service.get(id));
    }

    @PostMapping("/{id}/clear")
    @PreAuthorize("hasAuthority('PAYMENT_PROCESS')")
    @Operation(summary = "The check cleared the bank")
    public PaymentDto clear(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.assertPaymentInBranch(id, BranchScope.of(jwt).require());
        return PaymentDto.from(service.clearCheck(id));
    }

    @PostMapping("/{id}/bounce")
    @PreAuthorize("hasAuthority('PAYMENT_PROCESS')")
    @Operation(summary = "The check bounced: the amount is due again")
    public PaymentDto bounce(@PathVariable UUID id, @Valid @RequestBody BounceRequest r,
                             @AuthenticationPrincipal Jwt jwt) {
        service.assertPaymentInBranch(id, BranchScope.of(jwt).require());
        return PaymentDto.from(service.bounceCheck(id, r.reason()));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('PAYMENT_PROCESS')")
    @Operation(summary = "Abandon a card payment that has not been completed")
    public PaymentDto cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.assertPaymentInBranch(id, BranchScope.of(jwt).require());
        return PaymentDto.from(service.cancel(id));
    }

    @PostMapping("/{id}/sync")
    @PreAuthorize("hasAuthority('PAYMENT_PROCESS')")
    @Operation(summary = "Ask the card processor for the current result (safe to repeat)")
    public PaymentDto sync(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.assertPaymentInBranch(id, BranchScope.of(jwt).require());
        return PaymentDto.from(service.syncCard(id));
    }

    @PostMapping("/{id}/refunds")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('REFUND_PROCESS')")
    @Operation(summary = "Refund all or part of one completed payment (money only; stock goes back through a sales return)")
    public RefundDto refund(@PathVariable UUID id, @Valid @RequestBody RefundRequest r,
                            @AuthenticationPrincipal Jwt jwt) {
        service.assertPaymentInBranch(id, BranchScope.of(jwt).require());
        return RefundDto.from(service.refund(id, r.amount(), r.reason(), jwt.getSubject()));
    }
}
