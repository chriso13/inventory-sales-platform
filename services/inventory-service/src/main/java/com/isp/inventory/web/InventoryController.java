package com.isp.inventory.web;

import com.isp.inventory.domain.MovementType;
import com.isp.inventory.service.ConversionService;
import com.isp.inventory.service.StockService;
import com.isp.inventory.web.Dtos.AdjustmentRequest;
import com.isp.inventory.web.Dtos.CaseAdjustmentRequest;
import com.isp.inventory.web.Dtos.CaseStockInRequest;
import com.isp.inventory.web.Dtos.ConversionDto;
import com.isp.inventory.web.Dtos.ConversionRequest;
import com.isp.inventory.web.Dtos.DashboardDto;
import com.isp.inventory.web.Dtos.MinLevelRequest;
import com.isp.inventory.web.Dtos.MovementDto;
import com.isp.inventory.web.Dtos.StockInRequest;
import com.isp.inventory.web.Dtos.StockItemDto;
import com.isp.inventory.web.Dtos.StockOutRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import com.isp.common.security.BranchScope;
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

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/inventory")
@Tag(name = "Inventory")
public class InventoryController {

    private final StockService service;
    private final ConversionService conversions;

    public InventoryController(StockService service, ConversionService conversions) {
        this.service = service;
        this.conversions = conversions;
    }

    @GetMapping("/items")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    @Operation(summary = "List stock levels (q matches SKU or name)")
    public Page<StockItemDto> items(@RequestParam(required = false) String q,
                                    @RequestParam(defaultValue = "false") boolean lowStock,
                                    @RequestParam(defaultValue = "false") boolean outOfStock,
                                    @RequestParam(required = false) String productType,
                                    @PageableDefault(size = 20, sort = "productName") Pageable pageable,
                                    @AuthenticationPrincipal Jwt jwt) {
        return service.search(BranchScope.of(jwt).filter(), q, lowStock, outOfStock, productType, pageable)
                .map(StockItemDto::from);
    }

    @GetMapping("/items/{productId}")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public StockItemDto item(@PathVariable UUID productId, @AuthenticationPrincipal Jwt jwt) {
        return StockItemDto.from(service.get(BranchScope.of(jwt).require(), productId));
    }

    @PutMapping("/items/{productId}/min-level")
    @PreAuthorize("hasAuthority('INVENTORY_ADJUST')")
    @Operation(summary = "Configure the minimum stock level (0 disables low-stock alerts)")
    public StockItemDto setMinLevel(@PathVariable UUID productId, @Valid @RequestBody MinLevelRequest request,
                                  @AuthenticationPrincipal Jwt jwt) {
        return StockItemDto.from(service.setMinLevel(BranchScope.of(jwt).require(), productId, request.minStockLevel()));
    }

    @GetMapping("/movements")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    @Operation(summary = "Stock movement history")
    public Page<MovementDto> movements(@RequestParam(required = false) UUID productId,
                                       @RequestParam(required = false) MovementType type,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                       @PageableDefault(size = 20, sort = "createdAt", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable,
                                       @AuthenticationPrincipal Jwt jwt) {
        return service.movements(BranchScope.of(jwt).filter(), productId, type, from, to, pageable).map(MovementDto::from);
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public DashboardDto dashboard(@AuthenticationPrincipal Jwt jwt) {
        var d = service.dashboard(BranchScope.of(jwt).filter());
        return new DashboardDto(d.totalProducts(), d.totalStockUnits(), d.lowStockProducts(), d.outOfStockProducts(),
                d.inventoryValue(), d.recentMovements().stream().map(MovementDto::from).toList());
    }

    @PostMapping("/stock-in")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INVENTORY_ADJUST')")
    @Operation(summary = "Receive stock (updates the weighted average cost)")
    public MovementDto stockIn(@Valid @RequestBody StockInRequest r, Authentication auth,
                               @AuthenticationPrincipal Jwt jwt) {
        return MovementDto.from(service.stockIn(BranchScope.of(jwt).require(), r.productId(), r.quantity(), r.unitCost(), r.reference(), auth.getName()));
    }

    @PostMapping("/stock-out")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INVENTORY_ADJUST')")
    @Operation(summary = "Remove stock manually (damage, internal use); cannot exceed available stock")
    public MovementDto stockOut(@Valid @RequestBody StockOutRequest r, Authentication auth,
                                @AuthenticationPrincipal Jwt jwt) {
        return MovementDto.from(service.stockOut(BranchScope.of(jwt).require(), r.productId(), r.quantity(), r.reference(), r.reason(), auth.getName()));
    }

    @PostMapping("/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INVENTORY_ADJUST')")
    @Operation(summary = "Set the counted quantity (stock take); a reason is required")
    public MovementDto adjust(@Valid @RequestBody AdjustmentRequest r, Authentication auth,
                               @AuthenticationPrincipal Jwt jwt) {
        return MovementDto.from(service.adjust(BranchScope.of(jwt).require(), r.productId(), r.newQuantity(), r.reason(), auth.getName()));
    }

    // ------------------------------------------------------------ wholesale cases and conversion
    @PostMapping("/cases/stock-in")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INVENTORY_ADJUST')")
    @Operation(summary = "Receive cases of a wholesale product (cost is per case)")
    public MovementDto caseStockIn(@Valid @RequestBody CaseStockInRequest r, Authentication auth,
                                   @AuthenticationPrincipal Jwt jwt) {
        return MovementDto.from(service.caseStockIn(BranchScope.of(jwt).require(), r.productId(), r.cases(), r.caseCost(),
                r.reference(), auth.getName()));
    }

    @PostMapping("/cases/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INVENTORY_ADJUST')")
    @Operation(summary = "Set the counted number of cases (stock take); a reason is required")
    public MovementDto caseAdjust(@Valid @RequestBody CaseAdjustmentRequest r, Authentication auth,
                                  @AuthenticationPrincipal Jwt jwt) {
        return MovementDto.from(service.caseAdjust(BranchScope.of(jwt).require(), r.productId(), r.newCases(), r.reason(),
                auth.getName()));
    }

    @PostMapping("/conversions")
    @PreAuthorize("hasAuthority('INVENTORY_CONVERT')")
    @Operation(summary = "Convert wholesale cases into retail units (atomic and idempotent; not a sale or a purchase)")
    public org.springframework.http.ResponseEntity<ConversionDto> convert(@Valid @RequestBody ConversionRequest r,
                                                                         Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        var result = conversions.convert(BranchScope.of(jwt).require(), r.productId(), r.cases(), r.idempotencyKey(),
                r.notes(), auth.getName());
        return org.springframework.http.ResponseEntity
                .status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ConversionDto.from(result.conversion(), result.replayed()));
    }

    @GetMapping("/conversions")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    @Operation(summary = "Wholesale-to-retail conversion history (filter by product, branch, user and date range)")
    public Page<ConversionDto> conversionHistory(@RequestParam(required = false) UUID productId,
                                                 @RequestParam(required = false) UUID branchId,
                                                 @RequestParam(required = false) String user,
                                                 @RequestParam(required = false) String q,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                                 @PageableDefault(size = 20, sort = "createdAt", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable,
                                                 @AuthenticationPrincipal Jwt jwt) {
        BranchScope scope = BranchScope.of(jwt);
        UUID branch = scope.filter() != null ? scope.filter() : branchId;    // branch staff are always limited to their own branch
        return conversions.history(branch, productId, user, q, from, to, pageable).map(c -> ConversionDto.from(c, false));
    }
}
