package com.isp.product.web;

import com.isp.common.security.BranchScope;
import com.isp.product.domain.ProductStatus;
import com.isp.product.service.ProductService;
import com.isp.product.web.Dtos.AssignBranchRequest;
import com.isp.product.web.Dtos.BranchAssignmentDto;
import com.isp.product.web.Dtos.CreateProductRequest;
import com.isp.product.web.Dtos.ProductDto;
import com.isp.product.web.Dtos.StatusRequest;
import com.isp.product.web.Dtos.UpdateProductRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
@RequestMapping("/api/v1/products")
@Tag(name = "Products")
public class ProductController {

    private final ProductService service;

    public ProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PRODUCT_VIEW')")
    @Operation(summary = "Search the products of the working branch (q matches name, SKU or barcode)")
    public Page<ProductDto> search(@RequestParam(required = false) String q,
                                   @RequestParam(required = false) UUID categoryId,
                                   @RequestParam(required = false) UUID supplierId,
                                   @RequestParam(required = false) ProductStatus status,
                                   @PageableDefault(size = 20, sort = "name") Pageable pageable,
                                   @AuthenticationPrincipal Jwt jwt) {
        return service.search(BranchScope.of(jwt), q, categoryId, supplierId, status, pageable);
    }

    @GetMapping("/by-code/{code}")
    @PreAuthorize("hasAuthority('PRODUCT_VIEW')")
    @Operation(summary = "Find one product by exact SKU or barcode (POS lookup)")
    public ProductDto byCode(@PathVariable String code, @AuthenticationPrincipal Jwt jwt) {
        return service.byCode(BranchScope.of(jwt), code);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PRODUCT_VIEW')")
    public ProductDto get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.get(BranchScope.of(jwt), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCT_CREATE')")
    public ProductDto create(@Valid @RequestBody CreateProductRequest request,
                             @AuthenticationPrincipal Jwt jwt) {
        return service.create(BranchScope.of(jwt), request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('PRODUCT_EDIT')")
    public ProductDto update(@PathVariable UUID id, @Valid @RequestBody UpdateProductRequest request,
                             @AuthenticationPrincipal Jwt jwt) {
        return service.update(BranchScope.of(jwt), id, request);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('PRODUCT_EDIT')")
    public ProductDto setStatus(@PathVariable UUID id, @Valid @RequestBody StatusRequest request,
                               @AuthenticationPrincipal Jwt jwt) {
        return service.setStatus(BranchScope.of(jwt), id, request.status());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PRODUCT_DELETE')")
    @Operation(summary = "Soft-delete a product")
    public void delete(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.delete(BranchScope.of(jwt), id);
    }

    @GetMapping("/catalog")
    @PreAuthorize("hasAuthority('PRODUCT_ASSIGN')")
    @Operation(summary = "Search the whole business catalogue to make a product available in your branch")
    public Page<ProductDto> catalog(@RequestParam(required = false) String q,
                                    @PageableDefault(size = 20, sort = "name") Pageable pageable,
                                    @AuthenticationPrincipal Jwt jwt) {
        return service.catalog(BranchScope.of(jwt), q, pageable);
    }

    @GetMapping("/{id}/branches")
    @PreAuthorize("hasAuthority('PRODUCT_ASSIGN')")
    @Operation(summary = "Branches where the product is available, with branch prices")
    public List<BranchAssignmentDto> assignments(@PathVariable UUID id) {
        return service.assignments(id);
    }

    @PutMapping("/{id}/branches/{branchId}")
    @PreAuthorize("hasAuthority('PRODUCT_ASSIGN')")
    @Operation(summary = "Make the product available in a branch, or change its branch price (null = business price)")
    public BranchAssignmentDto assign(@PathVariable UUID id, @PathVariable UUID branchId,
                                      @Valid @RequestBody AssignBranchRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        return service.assign(BranchScope.of(jwt), id, branchId, request.priceOverride());
    }

    @DeleteMapping("/{id}/branches/{branchId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PRODUCT_ASSIGN')")
    @Operation(summary = "Remove the product from a branch (its stock history is kept)")
    public void unassign(@PathVariable UUID id, @PathVariable UUID branchId, @AuthenticationPrincipal Jwt jwt) {
        service.unassign(BranchScope.of(jwt), id, branchId);
    }
}
