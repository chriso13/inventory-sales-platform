package com.isp.purchasing.web;

import com.isp.purchasing.service.PayableService;
import com.isp.purchasing.web.Dtos.AgingRow;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Service-to-service only (X-Internal-Key): reporting-service reads what the business owes, per currency. */
@RestController
@RequestMapping("/internal/payables")
@Hidden
public class InternalPayableController {

    private final PayableService payables;

    InternalPayableController(PayableService payables) {
        this.payables = payables;
    }

    /** Every branch, one total row per bill currency (a bill is paid in its own currency, never converted here). */
    @GetMapping("/aging")
    public List<AgingRow> aging(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return payables.aging(null, asOf).totals();
    }
}
