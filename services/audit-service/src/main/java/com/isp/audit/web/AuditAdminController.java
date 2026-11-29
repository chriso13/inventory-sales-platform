package com.isp.audit.web;

import com.isp.audit.service.AccessLog;
import com.isp.audit.service.ArchiveService;
import com.isp.audit.service.ArchiveService.Archive;
import com.isp.audit.service.AuditAccess;
import com.isp.audit.service.AuditExportService;
import com.isp.audit.service.AuditQueryService.Filter;
import com.isp.audit.service.AuditReportService;
import com.isp.audit.service.AuditReportService.Def;
import com.isp.audit.service.AuditSettingsService;
import com.isp.audit.service.AuditSettingsService.Settings;
import com.isp.audit.service.VerificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Export, saved reports, settings, archives and the verification history. None of it can change an audit line. */
@RestController
@RequestMapping("/api/v1/audit")
@Tag(name = "Audit export, reports and archive")
public class AuditAdminController {

    private static final String CAN_VIEW = "hasAnyAuthority('AUDIT_VIEW','AUDIT_VIEW_FINANCIAL','AUDIT_VIEW_SECURITY')";

    private final AuditExportService exporter;
    private final AuditReportService reports;
    private final AuditSettingsService settings;
    private final ArchiveService archives;
    private final VerificationService verification;
    private final AccessLog accessLog;

    public AuditAdminController(AuditExportService exporter, AuditReportService reports, AuditSettingsService settings,
                                ArchiveService archives, VerificationService verification, AccessLog accessLog) {
        this.exporter = exporter;
        this.reports = reports;
        this.settings = settings;
        this.archives = archives;
        this.verification = verification;
        this.accessLog = accessLog;
    }

    // ------------------------------------------------------------------ export
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('AUDIT_EXPORT') and " + CAN_VIEW)
    @Operation(summary = "Download the current search as Excel, PDF or CSV (only what the caller may see)")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal Jwt jwt,
                                         @RequestParam(defaultValue = "XLSX") String format,
                                         @RequestParam(required = false) String tz,
                                         @RequestParam(required = false) Instant from,
                                         @RequestParam(required = false) Instant to,
                                         @RequestParam(required = false) String module,
                                         @RequestParam(required = false) String action,
                                         @RequestParam(required = false) String entityType,
                                         @RequestParam(required = false) String entityId,
                                         @RequestParam(required = false) String actorUserId,
                                         @RequestParam(required = false) String outcome,
                                         @RequestParam(required = false) String sensitivity,
                                         @RequestParam(required = false) UUID branchId,
                                         @RequestParam(required = false) String correlationId,
                                         @RequestParam(required = false) String q) {
        AuditAccess access = AuditAccess.of(jwt);
        ZoneId zone = zone(tz);
        AuditExportService.Output out = exporter.build(new Filter(from, to, module, action, entityType, entityId,
                actorUserId, outcome, sensitivity, branchId, correlationId, q), access, format, zone, "Audit trail");
        accessLog.log(access.userId(), access.userName(), "EXPORT",
                format.toUpperCase() + " " + out.rows() + " lines" + (out.truncated() ? " (cut)" : ""));
        return file(out.fileName(), out.contentType(), out.bytes());
    }

    // ------------------------------------------------------------------ saved reports
    @GetMapping("/reports")
    @PreAuthorize("hasAuthority('AUDIT_REPORT_MANAGE')")
    public List<Def> reports(@AuthenticationPrincipal Jwt jwt) {
        return reports.list(AuditAccess.of(jwt));
    }

    @PostMapping("/reports")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('AUDIT_REPORT_MANAGE')")
    public Def createReport(@RequestBody AuditReportService.Request body, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        Def d = reports.create(body, access);
        accessLog.log(access.userId(), access.userName(), "REPORT_CREATE", d.name() + " " + d.frequency());
        return d;
    }

    public record ActiveRequest(boolean active) { }

    @PutMapping("/reports/{id}/active")
    @PreAuthorize("hasAuthority('AUDIT_REPORT_MANAGE')")
    public Def setActive(@PathVariable long id, @RequestBody ActiveRequest body, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        Def d = reports.setActive(id, body.active(), access);
        accessLog.log(access.userId(), access.userName(), "REPORT_ACTIVE", d.name() + " " + body.active());
        return d;
    }

    @DeleteMapping("/reports/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('AUDIT_REPORT_MANAGE')")
    public void deleteReport(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        reports.delete(id, access);
        accessLog.log(access.userId(), access.userName(), "REPORT_DELETE", String.valueOf(id));
    }

    @PostMapping("/reports/{id}/run")
    @PreAuthorize("hasAuthority('AUDIT_REPORT_MANAGE')")
    @Operation(summary = "Run a saved report now for the period so far")
    public AuditReportService.Run runReport(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        AuditReportService.Run r = reports.runNow(id, access);
        accessLog.log(access.userId(), access.userName(), "REPORT_RUN", String.valueOf(id));
        return r;
    }

    @GetMapping("/reports/{id}/runs")
    @PreAuthorize("hasAuthority('AUDIT_REPORT_MANAGE')")
    public List<AuditReportService.Run> runs(@PathVariable long id, @AuthenticationPrincipal Jwt jwt,
                                             @RequestParam(defaultValue = "30") int limit) {
        return reports.runs(id, AuditAccess.of(jwt), limit);
    }

    @GetMapping("/reports/runs/{runId}/download")
    @PreAuthorize("hasAuthority('AUDIT_REPORT_MANAGE')")
    public ResponseEntity<byte[]> downloadRun(@PathVariable long runId, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        AuditReportService.File f = reports.download(runId, access);
        accessLog.log(access.userId(), access.userName(), "REPORT_DOWNLOAD", String.valueOf(runId));
        return file(f.fileName(), f.contentType(), f.content());
    }

    // ------------------------------------------------------------------ settings and archives
    @GetMapping("/settings")
    @PreAuthorize("hasAuthority('AUDIT_SETTINGS')")
    public Settings settings() {
        return settings.get();
    }

    public record SettingsRequest(int archiveAfterMonths, boolean nightlyVerify) { }

    @PutMapping("/settings")
    @PreAuthorize("hasAuthority('AUDIT_SETTINGS')")
    public Settings updateSettings(@RequestBody SettingsRequest body, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        Settings s = settings.update(body.archiveAfterMonths(), body.nightlyVerify());
        accessLog.log(access.userId(), access.userName(), "SETTINGS",
                "archiveAfterMonths=" + s.archiveAfterMonths() + " nightlyVerify=" + s.nightlyVerify());
        return s;
    }

    @GetMapping("/archives")
    @PreAuthorize("hasAuthority('AUDIT_SETTINGS')")
    public List<Archive> archives() {
        return archives.list();
    }

    @PostMapping("/archives/run")
    @PreAuthorize("hasAuthority('AUDIT_SETTINGS')")
    @Operation(summary = "Archive one finished month (month=YYYY-MM) or, without it, every month that is due")
    public List<Archive> runArchive(@RequestParam(required = false) String month, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        List<Archive> result;
        if (month != null && !month.isBlank()) {
            result = List.of(archives.archiveMonth(YearMonth.parse(month.trim()), access.userName()));
        } else {
            archives.runDue(access.userName());
            result = archives.list();
        }
        accessLog.log(access.userId(), access.userName(), "ARCHIVE", month == null ? "due months" : month);
        return result;
    }

    @GetMapping("/archives/{id}/download")
    @PreAuthorize("hasAuthority('AUDIT_SETTINGS')")
    public ResponseEntity<byte[]> downloadArchive(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        ArchiveService.Download d = archives.download(id);
        accessLog.log(access.userId(), access.userName(), "ARCHIVE_DOWNLOAD", String.valueOf(id));
        return file(d.fileName(), "application/gzip", d.content());
    }

    // ------------------------------------------------------------------ verification history
    @GetMapping("/integrity/runs")
    @PreAuthorize("hasAuthority('AUDIT_VERIFY')")
    public List<VerificationService.Run> verificationRuns() {
        return verification.recent(30);
    }

    // ------------------------------------------------------------------ helpers
    private static ResponseEntity<byte[]> file(String name, String contentType, byte[] bytes) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(name, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType(contentType))
                .body(bytes);
    }

    /** The browser's time zone, so times in the file match what the person sees on screen. */
    private static ZoneId zone(String tz) {
        try {
            return tz == null || tz.isBlank() ? ZoneId.of("America/New_York") : ZoneId.of(tz.trim());
        } catch (RuntimeException e) {
            return ZoneId.of("America/New_York");
        }
    }
}
