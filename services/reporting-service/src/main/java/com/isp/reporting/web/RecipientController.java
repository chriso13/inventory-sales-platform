package com.isp.reporting.web;

import com.isp.common.security.Permissions;
import com.isp.reporting.web.Dtos.RecipientDto;
import com.isp.reporting.web.Dtos.RecipientRequest;
import com.isp.reporting.service.RecipientService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * People without a user account who also receive the scheduled reports by email. Users with the
 * REPORT_RECEIVE_EMAIL permission receive them automatically (manage that through their roles).
 */
@RestController
@RequestMapping("/api/v1/reports/recipients")
@Tag(name = "Report recipients")
@PreAuthorize("hasAuthority('" + Permissions.REPORT_MANAGE_RECIPIENTS + "')")
public class RecipientController {

    private final RecipientService service;

    public RecipientController(RecipientService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List the extra recipients")
    public List<RecipientDto> list() {
        return service.listExtras().stream().map(RecipientDto::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RecipientDto add(@Valid @RequestBody RecipientRequest request) {
        return RecipientDto.from(service.addExtra(request.toEntity()));
    }

    @PutMapping("/{id}")
    public RecipientDto update(@PathVariable UUID id, @Valid @RequestBody RecipientRequest request) {
        return RecipientDto.from(service.updateExtra(id, request.toEntity()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.deleteExtra(id);
    }
}
