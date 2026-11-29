package com.isp.credit.web;

import com.isp.credit.service.CreditReportService;
import com.isp.credit.service.CreditReportService.CreditReport;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** Service-to-service only (X-Internal-Key): reporting-service reads the credit figures of a period. */
@RestController
@RequestMapping("/internal/credits")
@Hidden
public class InternalCreditController {

    private final CreditReportService reports;
    private final com.isp.credit.service.ReceivableService receivables;

    InternalCreditController(CreditReportService reports, com.isp.credit.service.ReceivableService receivables) {
        this.reports = reports;
        this.receivables = receivables;
    }

    /** What customers owe, every branch, in the usual buckets of days past the due date. */
    @GetMapping("/aging")
    public com.isp.credit.web.Dtos.ReceivableAgingRow aging(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return receivables.aging(null, asOf).totals();
    }

    @GetMapping("/report")
    public CreditReport report(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.report(from, to);
    }
}
