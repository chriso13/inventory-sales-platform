package com.isp.purchasing.web;

import com.isp.common.security.BranchScope;
import com.isp.common.security.Permissions;
import com.isp.purchasing.domain.BillStatus;
import com.isp.purchasing.domain.SupplierBill;
import com.isp.purchasing.service.PayableService;
import com.isp.purchasing.service.PayableService.Actor;
import com.isp.purchasing.web.Dtos.AgingDto;
import com.isp.purchasing.web.Dtos.BillDto;
import com.isp.purchasing.web.Dtos.BillRequest;
import com.isp.purchasing.web.Dtos.BillSummaryDto;
import com.isp.purchasing.web.Dtos.BillableOrderDto;
import com.isp.purchasing.web.Dtos.PayRequest;
import com.isp.purchasing.web.Dtos.ReasonRequest;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payables")
@Tag(name = "Accounts payable")
public class PayableController {

    private final PayableService service;
    private final Clock clock;

    public PayableController(PayableService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    @GetMapping("/bills")
    @PreAuthorize("hasAuthority('" + Permissions.AP_VIEW + "')")
    @Operation(summary = "Supplier bills of your branch (head office in All branches: every branch)")
    public Page<BillSummaryDto> list(@RequestParam(required = false) BillStatus status,
                                     @RequestParam(required = false) UUID supplierId,
                                     @RequestParam(defaultValue = "false") boolean overdue,
                                     @RequestParam(required = false) String q,
                                     @PageableDefault(size = 20, sort = "dueDate", direction = Sort.Direction.ASC)
                                     Pageable pageable, @AuthenticationPrincipal Jwt jwt) {
        LocalDate today = LocalDate.now(clock);
        return service.search(BranchScope.of(jwt).filter(), status, supplierId, overdue, q, pageable)
                .map(b -> BillSummaryDto.from(b, today));
    }

    @GetMapping("/bills/{id}")
    @PreAuthorize("hasAuthority('" + Permissions.AP_VIEW + "')")
    public BillDto get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.get(id, BranchScope.of(jwt).filter()));
    }

    @GetMapping("/billable-orders")
    @PreAuthorize("hasAuthority('" + Permissions.AP_CREATE + "')")
    @Operation(summary = "Received orders of your working branch that can still be billed")
    public List<BillableOrderDto> billable(@AuthenticationPrincipal Jwt jwt) {
        return service.billableOrders(BranchScope.of(jwt).require());
    }

    @GetMapping("/aging")
    @PreAuthorize("hasAuthority('" + Permissions.AP_VIEW + "')")
    @Operation(summary = "What is owed to suppliers by how late it is, per currency")
    public AgingDto aging(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
                          @AuthenticationPrincipal Jwt jwt) {
        return service.aging(BranchScope.of(jwt).filter(), asOf);
    }

    @PostMapping("/bills")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + Permissions.AP_CREATE + "')")
    @Operation(summary = "Record a supplier invoice, optionally against a received purchase order")
    public BillDto create(@Valid @RequestBody BillRequest request, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.create(request, actor(jwt)));
    }

    @PostMapping("/bills/{id}/void")
    @PreAuthorize("hasAuthority('" + Permissions.AP_CREATE + "')")
    @Operation(summary = "Void a bill that has no payments")
    public BillDto voidBill(@PathVariable UUID id, @Valid @RequestBody ReasonRequest body, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.voidBill(id, body.reason(), actor(jwt)));
    }

    @PostMapping("/bills/{id}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + Permissions.AP_PAY + "')")
    @Operation(summary = "Pay all or part of a bill (never more than is owed)")
    public BillDto pay(@PathVariable UUID id, @Valid @RequestBody PayRequest request, @AuthenticationPrincipal Jwt jwt) {
        service.pay(id, request, actor(jwt));
        return dto(service.get(id, BranchScope.of(jwt).filter()));
    }

    @PostMapping("/payments/{paymentId}/void")
    @PreAuthorize("hasAuthority('" + Permissions.AP_PAY + "')")
    @Operation(summary = "Take back a payment that was entered by mistake")
    public BillDto voidPayment(@PathVariable UUID paymentId, @Valid @RequestBody ReasonRequest body,
                               @AuthenticationPrincipal Jwt jwt) {
        UUID billId = service.voidPayment(paymentId, body.reason(), actor(jwt)).getBillId();
        return dto(service.get(billId, BranchScope.of(jwt).filter()));
    }

    private BillDto dto(SupplierBill b) {
        return BillDto.from(b, service.paymentsOf(b.getId()), LocalDate.now(clock));
    }

    private static Actor actor(Jwt jwt) {
        BranchScope scope = BranchScope.of(jwt);
        String name = jwt.getClaimAsString("name");
        return new Actor(jwt.getSubject(), name != null ? name : jwt.getClaimAsString("username"), scope.branchId(),
                scope.headOffice());
    }
}
