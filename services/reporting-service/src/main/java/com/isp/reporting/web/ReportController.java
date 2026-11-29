package com.isp.reporting.web;

import com.isp.common.security.BranchScope;
import com.isp.common.security.Permissions;
import com.isp.common.web.BusinessException;
import com.isp.messaging.audit.AuditEvent;
import com.isp.reporting.audit.Auditor;
import com.isp.reporting.domain.Report;
import com.isp.reporting.domain.ReportStatus;
import com.isp.reporting.domain.ReportType;
import com.isp.reporting.repo.ReportFileStore;
import com.isp.reporting.repo.ReportRepository;
import com.isp.reporting.service.ReportGenerationService;
import com.isp.reporting.web.Dtos.GenerateRequest;
import com.isp.reporting.web.Dtos.ReportDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "Reports")
public class ReportController {

    private final ReportRepository reports;
    private final ReportFileStore files;
    private final ReportGenerationService generation;
    private final FileResponder responder;
    private final Auditor auditor;

    public ReportController(ReportRepository reports, ReportFileStore files, ReportGenerationService generation,
                            FileResponder responder, Auditor auditor) {
        this.auditor = auditor;
        this.responder = responder;
        this.reports = reports;
        this.files = files;
        this.generation = generation;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + Permissions.REPORT_VIEW + "')")
    @Operation(summary = "List reports, newest first")
    @Transactional(readOnly = true)
    public Page<ReportDto> list(@RequestParam(required = false) ReportType type,
                                @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
                                Pageable pageable, @AuthenticationPrincipal Jwt jwt) {
        return reports.list(type, BranchScope.of(jwt).filter(), pageable).map(r -> ReportDto.from(r, files.list(r.getId())));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Permissions.REPORT_VIEW + "')")
    @Transactional(readOnly = true)
    public ReportDto get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        Report r = find(id, jwt);
        return ReportDto.from(r, files.list(id));
    }

    @PostMapping("/generate")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + Permissions.REPORT_GENERATE + "')")
    @Operation(summary = "Generate a report now",
            description = "WEEKLY / MONTHLY / ANNUAL: the last finished period, or the one containing referenceDate. "
                    + "CUSTOM: startDate and endDate (at most 366 days). headerId picks the header template (default header "
                    + "when empty). Manual reports are not emailed. The report is for the branch you are working in; a head office user "
                    + "in All branches mode gets the overall report (every branch converted to the business currency).")
    public ReportDto generate(@Valid @RequestBody GenerateRequest request, @AuthenticationPrincipal Jwt jwt) {
        Report r;
        try {
            r = generation.generateManual(request.type(), request.startDate(), request.endDate(),
                    request.referenceDate(), request.language(), request.headerId(), jwt.getSubject(), BranchScope.of(jwt));
        } catch (RuntimeException e) {
            auditor.saveSeparately(auditor.line("REPORT", "GENERATE").entity("REPORT", null, request.type().name())
                    .outcome(AuditEvent.FAILURE).summary("Report " + request.type() + " could not be generated")
                    .reason(e.getMessage()));
            throw e;
        }
        auditor.save(auditor.line("REPORT", "GENERATE").entity("REPORT", r.getId(), r.getTitle())
                .branch(r.getBranchId()).outcome(AuditEvent.SUCCESS)
                .summary("Report generated: " + r.getTitle())
                .after(Auditor.map("type", r.getType().name(), "from", String.valueOf(r.getPeriodStart()),
                        "to", String.valueOf(r.getPeriodEnd()))));
        return ReportDto.from(r, files.list(r.getId()));
    }

    @GetMapping("/{id}/download")
    @PreAuthorize("hasAuthority('" + Permissions.REPORT_DOWNLOAD + "')")
    @Operation(summary = "Download the PDF or the Excel file", description = "format = pdf or xlsx")
    public ResponseEntity<byte[]> download(@PathVariable UUID id, @RequestParam(defaultValue = "pdf") String format,
                                           @AuthenticationPrincipal Jwt jwt) {
        Report r = find(id, jwt);
        if (r.getStatus() != ReportStatus.READY) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.report_not_ready");
        }
        auditor.save(auditor.line("REPORT", "DOWNLOAD").entity("REPORT", r.getId(), r.getTitle())
                .branch(r.getBranchId()).outcome(AuditEvent.SUCCESS)
                .summary("Report downloaded as " + format + ": " + r.getTitle())
                .after(Auditor.map("format", format)));
        return responder.respond(id, format);
    }

    /** A report of another branch (or the overall report, for branch staff) does not exist as far as the caller knows. */
    private Report find(UUID id, Jwt jwt) {
        Report r = reports.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.report_not_found"));
        UUID mine = BranchScope.of(jwt).filter();
        if (mine != null && !mine.equals(r.getBranchId())) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.report_not_found");
        }
        return r;
    }
}
