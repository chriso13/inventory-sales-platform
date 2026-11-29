package com.isp.branch.web;

import com.isp.branch.domain.Branch;
import com.isp.branch.service.Actor;
import com.isp.branch.service.ExchangeRateService;
import com.isp.branch.service.BranchService;
import com.isp.branch.web.Dtos.BranchDto;
import com.isp.branch.web.Dtos.BranchRequest;
import com.isp.branch.web.Dtos.BusinessDto;
import com.isp.branch.web.Dtos.BusinessRequest;
import com.isp.branch.web.Dtos.ContextDto;
import com.isp.branch.web.Dtos.ConversionDto;
import com.isp.branch.web.Dtos.RateDto;
import com.isp.branch.web.Dtos.RateRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/branches")
@Tag(name = "Branches: business, branches, exchange rates")
public class BranchController {

    private final BranchService service;
    private final ExchangeRateService rates;

    public BranchController(BranchService service, ExchangeRateService rates) {
        this.service = service;
        this.rates = rates;
    }

    static Actor actor(Jwt jwt) {
        String name = jwt.getClaimAsString("name");
        return new Actor(jwt.getSubject(), name != null ? name : jwt.getClaimAsString("username"));
    }

    @GetMapping("/context")
    @Operation(summary = "Business and branches for the signed-in user; showBranches is false for a single shop")
    public ContextDto context() {
        var b = service.business();
        List<BranchDto> branchList = service.branches().stream().filter(Branch::isActive).map(BranchDto::from).toList();
        return new ContextDto(BusinessDto.from(b), b.isMultiBranch() && branchList.size() > 1, branchList);
    }

    @GetMapping("/business")
    @PreAuthorize("hasAnyAuthority('BRANCH_VIEW','BUSINESS_MANAGE')")
    public BusinessDto business() {
        return BusinessDto.from(service.business());
    }

    @PutMapping("/business")
    @PreAuthorize("hasAuthority('BUSINESS_MANAGE')")
    @Operation(summary = "Business name, type (Retail, Wholesale, Mixed), multi-branch switch and default currency")
    public BusinessDto updateBusiness(@Valid @RequestBody BusinessRequest r, @AuthenticationPrincipal Jwt jwt) {
        return BusinessDto.from(service.updateBusiness(r.name(), r.mode(), r.multiBranch(), r.defaultCurrency(), actor(jwt)));
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('BRANCH_VIEW','BRANCH_MANAGE')")
    public List<BranchDto> branches() {
        return service.branches().stream().map(BranchDto::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('BRANCH_MANAGE')")
    @Operation(summary = "Create a branch ")
    public BranchDto createBranch(@Valid @RequestBody BranchRequest r) {
        return BranchDto.from(service.createBranch(r));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('BRANCH_MANAGE')")
    public BranchDto updateBranch(@PathVariable UUID id, @Valid @RequestBody BranchRequest r) {
        return BranchDto.from(service.updateBranch(id, r));
    }

    @GetMapping("/exchange-rates")
    @PreAuthorize("hasAnyAuthority('BRANCH_VIEW','BUSINESS_MANAGE')")
    public List<RateDto> rates() {
        return rates.list().stream().map(RateDto::from).toList();
    }

    @PostMapping("/exchange-rates")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('BUSINESS_MANAGE')")
    @Operation(summary = "Enter a dated rate; the same pair and date replaces the earlier entry")
    public RateDto saveRate(@Valid @RequestBody RateRequest r, @AuthenticationPrincipal Jwt jwt) {
        return RateDto.from(rates.save(r.fromCurrency(), r.toCurrency(), r.rate(), r.effectiveDate(), actor(jwt)));
    }

    @DeleteMapping("/exchange-rates/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('BUSINESS_MANAGE')")
    public void deleteRate(@PathVariable UUID id) {
        rates.delete(id);
    }

    @GetMapping("/exchange-rates/convert")
    @Operation(summary = "The rate in force on a date (uses the inverse pair when only that one exists)")
    public ConversionDto convert(@RequestParam String from, @RequestParam String to,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return rates.rate(from, to, date != null ? date : LocalDate.now());
    }
}
