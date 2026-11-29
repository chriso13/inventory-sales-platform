package com.isp.credit.web;

import com.isp.common.web.BusinessException;
import com.isp.credit.domain.CreditPayment;
import com.isp.credit.service.CreditPaymentService;
import com.isp.credit.service.CreditPaymentService.Command;
import com.isp.credit.service.CreditPurchaseService;
import com.isp.credit.service.CreditPurchaseService.Outcome;
import com.isp.credit.service.CreditQueryService;
import com.isp.credit.web.Dtos.BounceRequest;
import com.isp.credit.web.Dtos.CardResultRequest;
import com.isp.credit.web.Dtos.PaymentDto;
import com.isp.credit.web.Dtos.PaymentRequest;
import com.isp.credit.web.Dtos.PurchaseDto;
import com.isp.credit.web.Dtos.PurchaseRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/credits")
@Tag(name = "Credit purchases and repayments")
public class CreditPaymentController {

    private final CreditPurchaseService purchases;
    private final CreditPaymentService payments;
    private final CreditQueryService queries;
    private final Clock clock;

    public CreditPaymentController(CreditPurchaseService purchases, CreditPaymentService payments,
                                   CreditQueryService queries, Clock clock) {
        this.purchases = purchases;
        this.payments = payments;
        this.queries = queries;
        this.clock = clock;
    }

    @PostMapping("/purchases")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CREDIT_PURCHASE')")
    @Operation(summary = "Charge a sale (waiting for payment) to the customer's credit. Rejected with 409 when the "
            + "sale is more than the available credit, or the account is suspended / expired / missing.")
    public PurchaseDto purchase(@Valid @RequestBody PurchaseRequest r, @AuthenticationPrincipal Jwt jwt) {
        Outcome o = purchases.authorize(r.saleId(), CreditAccountController.actor(jwt),
                com.isp.common.security.BranchScope.of(jwt).require());
        if (!o.approved()) {                                   // thrown here, after the rejection was recorded
            throw new BusinessException(HttpStatus.CONFLICT, o.rejectCode(), o.rejectArgs());
        }
        return PurchaseDto.from(o.purchase(), LocalDate.now(clock));
    }

    @PostMapping("/payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CREDIT_PAYMENT')")
    @Operation(summary = "Record a repayment: full=true pays everything owed, otherwise an installment of amount. "
            + "CASH is applied at once; CHECK, CREDIT_CARD and DEBIT_CARD stay PENDING until confirmed.")
    public PaymentDto pay(@Valid @RequestBody PaymentRequest r,
                          @RequestHeader(value = "Idempotency-Key", required = false) String key,
                          @AuthenticationPrincipal Jwt jwt) {
        String k = key == null ? null : (key.length() > 100 ? key.substring(0, 100) : key);
        CreditPayment p = payments.create(new Command(r.accountId(), r.amount(), r.full(), r.method(),
                r.checkNumber(), r.checkBank(), k, com.isp.common.security.BranchScope.of(jwt).require()),
                CreditAccountController.actor(jwt));
        return PaymentDto.from(p);
    }

    @GetMapping("/payments/{id}")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    public PaymentDto get(@PathVariable UUID id) {
        return queries.payment(id);
    }

    @PostMapping("/payments/{id}/clear")
    @PreAuthorize("hasAuthority('CREDIT_PAYMENT')")
    @Operation(summary = "The check cleared the bank: the balance goes down and the credit is available again")
    public PaymentDto clear(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return PaymentDto.from(payments.clearCheck(id, CreditAccountController.actor(jwt)));
    }

    @PostMapping("/payments/{id}/bounce")
    @PreAuthorize("hasAuthority('CREDIT_PAYMENT')")
    @Operation(summary = "The check came back unpaid: nothing is restored")
    public PaymentDto bounce(@PathVariable UUID id, @Valid @RequestBody BounceRequest r,
                             @AuthenticationPrincipal Jwt jwt) {
        return PaymentDto.from(payments.bounceCheck(id, r.reason(), CreditAccountController.actor(jwt)));
    }
}
