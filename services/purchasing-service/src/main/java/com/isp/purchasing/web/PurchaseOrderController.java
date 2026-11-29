package com.isp.purchasing.web;

import com.isp.common.security.BranchScope;
import com.isp.common.security.Permissions;
import com.isp.purchasing.domain.PoStatus;
import com.isp.purchasing.domain.PurchaseOrder;
import com.isp.purchasing.service.BranchClient;
import com.isp.purchasing.service.PurchaseOrderService;
import com.isp.purchasing.service.PurchaseOrderService.Actor;
import com.isp.purchasing.web.Dtos.CommentRequest;
import com.isp.purchasing.web.Dtos.OrderableProductDto;
import com.isp.purchasing.web.Dtos.PoRequest;
import com.isp.purchasing.web.Dtos.PolicyDto;
import com.isp.purchasing.web.Dtos.PolicyRequest;
import com.isp.purchasing.web.Dtos.PurchaseOrderDto;
import com.isp.purchasing.web.Dtos.PurchaseOrderSummaryDto;
import com.isp.purchasing.web.Dtos.ReceiveRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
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

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/purchase-orders")
@Tag(name = "Purchase orders")
public class PurchaseOrderController {

    private final PurchaseOrderService service;
    private final BranchClient branches;

    public PurchaseOrderController(PurchaseOrderService service, BranchClient branches) {
        this.service = service;
        this.branches = branches;
    }

    // ---------------------------------------------------------------- reads
    @GetMapping
    @PreAuthorize("hasAuthority('" + Permissions.PO_VIEW + "')")
    @Operation(summary = "List purchase orders of your branch (head office in All branches: every branch)")
    public Page<PurchaseOrderSummaryDto> list(@RequestParam(required = false) PoStatus status,
                                              @RequestParam(required = false) UUID supplierId,
                                              @RequestParam(required = false) String q,
                                              @PageableDefault(size = 20, sort = "createdAt",
                                                      direction = Sort.Direction.DESC) Pageable pageable,
                                              @AuthenticationPrincipal Jwt jwt) {
        return service.search(BranchScope.of(jwt).filter(), status, supplierId, q, pageable)
                .map(PurchaseOrderSummaryDto::from);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Permissions.PO_VIEW + "')")
    public PurchaseOrderDto get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.get(id, BranchScope.of(jwt).filter()));
    }

    @GetMapping("/orderable-products")
    @PreAuthorize("hasAuthority('" + Permissions.PO_CREATE + "')")
    @Operation(summary = "Products your working branch can order")
    public List<OrderableProductDto> orderable(@AuthenticationPrincipal Jwt jwt) {
        return service.orderable(BranchScope.of(jwt).require());
    }

    @GetMapping("/policy")
    @PreAuthorize("hasAuthority('" + Permissions.PO_VIEW + "')")
    public PolicyDto policy() {
        return PolicyDto.from(service.policy(), branches.defaultCurrency());
    }

    @PutMapping("/policy")
    @PreAuthorize("hasAuthority('" + Permissions.PO_POLICY + "')")
    @Operation(summary = "Approval limits (business currency) and the self-approval switch")
    public PolicyDto updatePolicy(@Valid @RequestBody PolicyRequest request, Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return PolicyDto.from(service.updatePolicy(request, actor(auth, jwt)), branches.defaultCurrency());
    }

    // ---------------------------------------------------------------- draft
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + Permissions.PO_CREATE + "')")
    public PurchaseOrderDto create(@Valid @RequestBody PoRequest request, Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.create(request, actor(auth, jwt)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Permissions.PO_CREATE + "')")
    public PurchaseOrderDto update(@PathVariable UUID id, @Valid @RequestBody PoRequest request, Authentication auth,
                                   @AuthenticationPrincipal Jwt jwt) {
        return dto(service.update(id, request, actor(auth, jwt)));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('" + Permissions.PO_CREATE + "')")
    @Operation(summary = "Send for approval (the steps depend on the total)")
    public PurchaseOrderDto submit(@PathVariable UUID id, Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.submit(id, actor(auth, jwt)));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('" + Permissions.PO_CREATE + "')")
    public PurchaseOrderDto cancel(@PathVariable UUID id, Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.cancel(id, actor(auth, jwt)));
    }

    // ---------------------------------------------------------------- approval
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAnyAuthority('" + Permissions.PO_APPROVE + "','" + Permissions.PO_APPROVE_HQ + "')")
    public PurchaseOrderDto approve(@PathVariable UUID id, @RequestBody(required = false) CommentRequest body,
                                    Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.approve(id, body == null ? null : body.comment(), actor(auth, jwt)));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyAuthority('" + Permissions.PO_APPROVE + "','" + Permissions.PO_APPROVE_HQ + "')")
    public PurchaseOrderDto reject(@PathVariable UUID id, @RequestBody(required = false) CommentRequest body,
                                   Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.reject(id, body == null ? null : body.comment(), actor(auth, jwt)));
    }

    // ---------------------------------------------------------------- receiving
    @PostMapping("/{id}/receive")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + Permissions.PO_RECEIVE + "')")
    @Operation(summary = "Record goods received into your branch's stock (partial receipts allowed)")
    public PurchaseOrderDto receive(@PathVariable UUID id, @Valid @RequestBody ReceiveRequest request,
                                    Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        service.receive(id, request, actor(auth, jwt));
        return dto(service.get(id, BranchScope.of(jwt).filter()));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('" + Permissions.PO_RECEIVE + "')")
    @Operation(summary = "Close a partly received order: nothing more will arrive")
    public PurchaseOrderDto close(@PathVariable UUID id, Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.close(id, actor(auth, jwt)));
    }

    // ---------------------------------------------------------------- helpers
    private PurchaseOrderDto dto(PurchaseOrder p) {
        return PurchaseOrderDto.from(p, service.receiptsOf(p.getId()));
    }

    private static Actor actor(Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        BranchScope scope = BranchScope.of(jwt);
        String name = jwt.getClaimAsString("name");
        boolean approve = has(auth, Permissions.PO_APPROVE);
        boolean approveHq = has(auth, Permissions.PO_APPROVE_HQ);
        return new Actor(jwt.getSubject(), name != null ? name : jwt.getClaimAsString("username"), scope.branchId(),
                scope.headOffice(), approve, approveHq);
    }

    private static boolean has(Authentication auth, String permission) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(permission));
    }
}
