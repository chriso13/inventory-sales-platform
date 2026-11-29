package com.isp.credit.web;

import com.isp.credit.domain.CreditStatus;
import com.isp.credit.domain.TransactionType;
import com.isp.credit.service.Actor;
import com.isp.credit.service.CreditAccountService;
import com.isp.credit.service.CreditQueryService;
import com.isp.credit.web.Dtos.AccountDto;
import com.isp.credit.web.Dtos.BalanceDto;
import com.isp.credit.web.Dtos.CreateAccountRequest;
import com.isp.credit.web.Dtos.CustomerOptionDto;
import com.isp.credit.web.Dtos.PaymentDto;
import com.isp.credit.web.Dtos.PurchaseDto;
import com.isp.credit.web.Dtos.StatementDto;
import com.isp.credit.web.Dtos.TransactionDto;
import com.isp.credit.web.Dtos.UpdateLimitRequest;
import com.isp.credit.web.Dtos.UpdateStatusRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/credits")
@Tag(name = "Customer credit accounts")
public class CreditAccountController {

    private final CreditAccountService service;
    private final CreditQueryService queries;

    public CreditAccountController(CreditAccountService service, CreditQueryService queries) {
        this.service = service;
        this.queries = queries;
    }

    static Actor actor(Jwt jwt) {
        String name = jwt.getClaimAsString("name");
        return new Actor(jwt.getSubject(), name != null ? name : jwt.getClaimAsString("username"));
    }

    @GetMapping("/accounts")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    @Operation(summary = "Search credit accounts (customer name or account number), optionally by status")
    public Page<AccountDto> list(@RequestParam(required = false) String q,
                                 @RequestParam(required = false) CreditStatus status,
                                 @PageableDefault(size = 20, sort = "accountNumber") Pageable pageable) {
        return queries.list(q, status, pageable);
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CREDIT_MANAGE')")
    @Operation(summary = "Create a credit account for a registered customer, with an individual credit limit")
    public AccountDto create(@Valid @RequestBody CreateAccountRequest r, @AuthenticationPrincipal Jwt jwt) {
        return queries.view(service.create(r.customerId(), r.creditLimit(), r.expiresOn(), r.notes(), actor(jwt)));
    }

    @GetMapping("/accounts/{id}")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    public AccountDto get(@PathVariable UUID id) {
        return queries.account(id);
    }

    @GetMapping("/accounts/customer/{customerId}")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    @Operation(summary = "The credit account of a customer (404 when the customer has none)")
    public AccountDto byCustomer(@PathVariable UUID customerId) {
        return queries.byCustomer(customerId);
    }

    @GetMapping("/accounts/{id}/balance")
    @PreAuthorize("hasAnyAuthority('CREDIT_VIEW','CREDIT_PURCHASE')")
    public BalanceDto balance(@PathVariable UUID id) {
        return queries.balance(id);
    }

    @GetMapping("/accounts/customer/{customerId}/balance")
    @PreAuthorize("hasAnyAuthority('CREDIT_VIEW','CREDIT_PURCHASE')")
    @Operation(summary = "Limit, balance and available credit of a customer (used by the POS)")
    public BalanceDto balanceByCustomer(@PathVariable UUID customerId) {
        return queries.balanceByCustomer(customerId);
    }

    @PutMapping("/accounts/{id}/limit")
    @PreAuthorize("hasAuthority('CREDIT_MANAGE')")
    @Operation(summary = "Increase or decrease the limit (never below the balance owed) and set the expiry date")
    public AccountDto limit(@PathVariable UUID id, @Valid @RequestBody UpdateLimitRequest r,
                            @AuthenticationPrincipal Jwt jwt) {
        return queries.view(service.changeLimit(id, r.creditLimit(), r.expiresOn(), r.reason(), actor(jwt)));
    }

    @PutMapping("/accounts/{id}/status")
    @PreAuthorize("hasAuthority('CREDIT_MANAGE')")
    @Operation(summary = "Suspend, reactivate or close (closing needs a zero balance)")
    public AccountDto status(@PathVariable UUID id, @Valid @RequestBody UpdateStatusRequest r,
                             @AuthenticationPrincipal Jwt jwt) {
        return queries.view(service.changeStatus(id, r.status(), r.reason(), actor(jwt)));
    }

    @GetMapping("/accounts/{id}/transactions")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    @Operation(summary = "The ledger: every purchase, repayment, limit and status change")
    public Page<TransactionDto> transactions(@PathVariable UUID id, @RequestParam(required = false) TransactionType type,
                                             @PageableDefault(size = 25) Pageable pageable) {
        return queries.transactions(id, type, pageable);
    }

    @GetMapping("/accounts/{id}/purchases")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    public List<PurchaseDto> purchases(@PathVariable UUID id) {
        return queries.purchases(id);
    }

    @GetMapping("/accounts/{id}/payments")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    public Page<PaymentDto> payments(@PathVariable UUID id, @PageableDefault(size = 25) Pageable pageable) {
        return queries.payments(id, pageable);
    }

    @GetMapping("/accounts/{id}/statement")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    @Operation(summary = "Credit statement for a period (default: the last 30 days)")
    public StatementDto statement(@PathVariable UUID id,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return queries.statement(id, from, to);
    }

    @GetMapping("/accounts/{id}/statement.csv")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    @Operation(summary = "The same statement as a CSV file (opens in Excel)")
    public ResponseEntity<byte[]> statementCsv(@PathVariable UUID id,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        String csv = queries.statementCsv(id, from, to);
        byte[] body = ("﻿" + csv).getBytes(StandardCharsets.UTF_8);       // BOM: Excel reads accents correctly
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"credit-statement.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(body);
    }

    @GetMapping("/customers")
    @PreAuthorize("hasAuthority('CREDIT_MANAGE')")
    @Operation(summary = "Active customers that do not have a credit account yet")
    public Page<CustomerOptionDto> customersWithoutAccount(@RequestParam(required = false) String q,
                                                           @PageableDefault(size = 10, sort = "displayName") Pageable pageable) {
        return queries.customersWithoutAccount(q, pageable);
    }
}
