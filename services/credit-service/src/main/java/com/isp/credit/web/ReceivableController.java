package com.isp.credit.web;

import com.isp.common.security.BranchScope;
import com.isp.common.security.Permissions;
import com.isp.common.web.BusinessException;
import com.isp.credit.domain.CreditPurchase;
import com.isp.credit.service.ReceivableService;
import com.isp.credit.web.Dtos.PurchaseDto;
import com.isp.credit.web.Dtos.ReceivableAgingDto;
import com.isp.credit.web.Dtos.WriteOffRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/credits/receivables")
@Tag(name = "Accounts receivable")
public class ReceivableController {

    private final ReceivableService service;
    private final Clock clock;

    public ReceivableController(ReceivableService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    @GetMapping("/aging")
    @PreAuthorize("hasAuthority('" + Permissions.CREDIT_VIEW + "')")
    @Operation(summary = "What customers owe by how late it is. Your branch's credit sales; head office in All branches: all")
    public ReceivableAgingDto aging(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
                                    @AuthenticationPrincipal Jwt jwt) {
        return service.aging(BranchScope.of(jwt).filter(), asOf);
    }

    @PostMapping("/purchases/{id}/write-off")
    @PreAuthorize("hasAuthority('" + Permissions.CREDIT_WRITEOFF + "')")
    @Operation(summary = "Head office writes an overdue purchase off as a bad debt (the account is suspended)")
    public PurchaseDto writeOff(@PathVariable UUID id, @Valid @RequestBody WriteOffRequest body,
                                @AuthenticationPrincipal Jwt jwt) {
        if (!BranchScope.of(jwt).headOffice()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.writeoff_head_office");
        }
        CreditPurchase p = service.writeOff(id, body.reason(), CreditAccountController.actor(jwt));
        return PurchaseDto.from(p, LocalDate.now(clock));
    }
}
