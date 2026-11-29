package com.isp.branch.web;

import com.isp.branch.domain.Branch;
import com.isp.branch.repo.BranchRepository;
import com.isp.branch.service.BranchService;
import com.isp.branch.service.ExchangeRateService;
import com.isp.branch.web.Dtos.BusinessDto;
import com.isp.branch.web.Dtos.ConversionDto;
import com.isp.branch.web.Dtos.BranchDto;
import com.isp.common.web.BusinessException;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

import java.util.List;
import java.util.UUID;

/** Service-to-service only (requires X-Internal-Key): other services check that a branch exists and is active. */
@RestController
@RequestMapping("/internal/branches")
@Hidden
public class InternalBranchController {

    private final BranchRepository branches;

    private final BranchService branchService;
    private final ExchangeRateService rates;

    public InternalBranchController(BranchRepository branches, BranchService branchService, ExchangeRateService rates) {
        this.branches = branches;
        this.branchService = branchService;
        this.rates = rates;
    }

    /** The business settings: reporting-service needs the default currency for the overall report. */
    @GetMapping("/business")
    @Transactional(readOnly = true)
    public BusinessDto business() {
        return BusinessDto.from(branchService.business());
    }

    /** The manual rate in force on a date (404 error.rate_missing when none was entered). */
    @GetMapping("/rate")
    public ConversionDto rate(@RequestParam String from, @RequestParam String to,
                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return rates.rate(from, to, date);
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<BranchDto> list() {
        return branches.findAllByOrderByMainDescNameAsc().stream().map(BranchDto::from).toList();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public BranchDto get(@PathVariable UUID id) {
        Branch b = branches.findById(id).orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.branch_not_found"));
        return BranchDto.from(b);
    }
}
