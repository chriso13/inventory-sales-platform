package com.isp.sales.web;

import com.isp.sales.domain.SaleStatus;
import com.isp.sales.service.SaleReturnService;
import com.isp.sales.service.SaleService;
import com.isp.sales.web.Dtos.CancelRequest;
import com.isp.sales.web.Dtos.CatalogItemDto;
import com.isp.sales.web.Dtos.CreateSaleRequest;
import com.isp.sales.web.Dtos.ReceiptDto;
import com.isp.sales.web.Dtos.ReturnDto;
import com.isp.sales.web.Dtos.ReturnRequest;
import com.isp.sales.web.Dtos.SaleDto;
import com.isp.sales.web.Dtos.SaleSummaryDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import com.isp.common.security.BranchScope;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/sales")
@Tag(name = "Sales")
public class SaleController {

    private final SaleService service;
    private final SaleReturnService returns;

    public SaleController(SaleService service, SaleReturnService returns) {
        this.service = service;
        this.returns = returns;
    }

    @GetMapping("/catalog")
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    @Operation(summary = "POS product lookup by SKU, barcode or name (active products with price)")
    public Page<CatalogItemDto> catalog(@RequestParam(required = false) String q,
                                        @RequestParam(required = false) java.util.UUID customerId,
                                        @PageableDefault(size = 48) Pageable pageable,
                                        @AuthenticationPrincipal Jwt jwt) {
        return service.catalog(BranchScope.of(jwt).require(), q, customerId, pageable);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    @Operation(summary = "Create a sale. Stock is reserved asynchronously: poll the sale until AWAITING_PAYMENT. "
            + "Send an Idempotency-Key header so a retried request cannot create a second sale.")
    public SaleDto create(@Valid @RequestBody CreateSaleRequest request,
                          @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                          @AuthenticationPrincipal Jwt jwt) {
        if (idempotencyKey != null && idempotencyKey.length() > 100) {
            idempotencyKey = idempotencyKey.substring(0, 100);
        }
        String name = jwt.getClaimAsString("name");
        return service.create(request, idempotencyKey, jwt.getSubject(),
                name != null ? name : jwt.getClaimAsString("username"), BranchScope.of(jwt).require());
    }

    @GetMapping
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public Page<SaleSummaryDto> search(@RequestParam(required = false) String q,
                                       @RequestParam(required = false) SaleStatus status,
                                       @RequestParam(required = false) UUID customerId,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                       @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
                                       @AuthenticationPrincipal Jwt jwt) {
        return service.search(BranchScope.of(jwt).filter(), q, status, customerId, from, to, pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public SaleDto get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.get(id, BranchScope.of(jwt).filter());
    }

    @GetMapping("/{id}/receipt")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    @Operation(summary = "Receipt data for browser printing")
    public ReceiptDto receipt(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.receipt(id, BranchScope.of(jwt).filter());
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('SALE_CANCEL')")
    @Operation(summary = "Cancel an unpaid sale (releases the reserved stock)")
    public SaleDto cancel(@PathVariable UUID id, @Valid @RequestBody CancelRequest request,
                          @AuthenticationPrincipal Jwt jwt) {
        return service.cancel(id, request.reason(), BranchScope.of(jwt).require());
    }

    @PostMapping("/{id}/returns")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('REFUND_PROCESS')")
    @Operation(summary = "Take goods back from a completed sale: restocks inventory and refunds the customer "
            + "(automatically spread over the payments of the sale)")
    public ReturnDto createReturn(@PathVariable UUID id, @Valid @RequestBody ReturnRequest request,
                                  @AuthenticationPrincipal Jwt jwt) {
        String name = jwt.getClaimAsString("name");
        return returns.create(id, request, jwt.getSubject(), name != null ? name : jwt.getClaimAsString("username"),
                BranchScope.of(jwt).require());
    }

    @GetMapping("/{id}/returns")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public List<ReturnDto> listReturns(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return returns.list(id, BranchScope.of(jwt).filter());
    }
}
