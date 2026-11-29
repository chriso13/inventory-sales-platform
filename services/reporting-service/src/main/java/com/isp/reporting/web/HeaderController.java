package com.isp.reporting.web;

import com.isp.common.security.Permissions;
import com.isp.reporting.service.ReportHeaderService;
import com.isp.reporting.web.Dtos.HeaderDto;
import com.isp.reporting.web.Dtos.HeaderRequest;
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

/** Header templates (company block and footer) that are chosen before a report is generated. */
@RestController
@RequestMapping("/api/v1/reports/headers")
@Tag(name = "Report headers")
@PreAuthorize("hasAuthority('" + Permissions.REPORT_GENERATE + "')")
public class HeaderController {

    private final ReportHeaderService service;

    public HeaderController(ReportHeaderService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List the header templates")
    public List<HeaderDto> list() {
        return service.list().stream().map(HeaderDto::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a header template", description = "isDefault = true makes it the header of the scheduled reports.")
    public HeaderDto add(@Valid @RequestBody HeaderRequest request) {
        return HeaderDto.from(service.create(request.toEntity()));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Change a header template")
    public HeaderDto update(@PathVariable UUID id, @Valid @RequestBody HeaderRequest request) {
        return HeaderDto.from(service.update(id, request.toEntity()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a header template", description = "Reports that already used it keep their printed header.")
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
