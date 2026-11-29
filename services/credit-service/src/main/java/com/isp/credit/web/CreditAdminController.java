package com.isp.credit.web;

import com.isp.credit.service.CreditQueryService;
import com.isp.credit.service.CreditReminderService;
import com.isp.credit.service.CreditSettingsService;
import com.isp.credit.web.Dtos.DashboardDto;
import com.isp.credit.web.Dtos.SettingsDto;
import com.isp.credit.web.Dtos.SettingsRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/credits")
@Tag(name = "Credit dashboard and settings")
public class CreditAdminController {

    private final CreditQueryService queries;
    private final CreditSettingsService settings;
    private final CreditReminderService reminders;

    public CreditAdminController(CreditQueryService queries, CreditSettingsService settings,
                                 CreditReminderService reminders) {
        this.queries = queries;
        this.settings = settings;
        this.reminders = reminders;
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasAuthority('CREDIT_VIEW')")
    @Operation(summary = "Totals and lists for the credit dashboard")
    public DashboardDto dashboard() {
        return queries.dashboard();
    }

    @GetMapping("/settings")
    @PreAuthorize("hasAnyAuthority('CREDIT_VIEW','CREDIT_MANAGE')")
    public SettingsDto settings() {
        return SettingsDto.from(settings.get());
    }

    @PutMapping("/settings")
    @PreAuthorize("hasAuthority('CREDIT_MANAGE')")
    @Operation(summary = "Days until a credit purchase is due, and when reminders are sent")
    public SettingsDto update(@Valid @RequestBody SettingsRequest r, @AuthenticationPrincipal Jwt jwt) {
        return SettingsDto.from(settings.update(r.paymentTermDays(), r.reminderDaysBefore(), r.remindersEnabled(),
                CreditAccountController.actor(jwt).name()));
    }

    @PostMapping("/settings/run-reminders")
    @PreAuthorize("hasAuthority('CREDIT_MANAGE')")
    @Operation(summary = "Send the payment reminders now (they also go out every morning)")
    public Map<String, Integer> runReminders() {
        return Map.of("sent", reminders.sendReminders());
    }
}
