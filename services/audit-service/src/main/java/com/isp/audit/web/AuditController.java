package com.isp.audit.web;

import com.isp.audit.service.AccessLog;
import com.isp.audit.service.AuditAlertService;
import com.isp.audit.service.AuditAlertService.AlertPage;
import com.isp.audit.service.AuditDashboardService;
import com.isp.audit.service.AuditDashboardService.Dashboard;
import com.isp.audit.service.AuditAccess;
import com.isp.audit.service.AuditQueryService;
import com.isp.audit.service.AuditQueryService.Filter;
import com.isp.audit.service.CheckpointService;
import com.isp.audit.service.CheckpointService.Checkpoint;
import com.isp.audit.service.IntegrityService;
import com.isp.audit.service.VerificationService;
import com.isp.audit.web.Dtos.MetaDto;
import com.isp.audit.web.Dtos.PageDto;
import com.isp.audit.web.Dtos.RecordDto;
import com.isp.audit.web.Dtos.RelatedDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only. There is no endpoint that changes or deletes an audit line. */
@RestController
@RequestMapping("/api/v1/audit")
@Tag(name = "Audit trail")
public class AuditController {

    private static final String CAN_VIEW = "hasAnyAuthority('AUDIT_VIEW','AUDIT_VIEW_FINANCIAL','AUDIT_VIEW_SECURITY')";

    private final AuditQueryService query;
    private final IntegrityService integrity;
    private final CheckpointService checkpoints;
    private final AccessLog accessLog;
    private final AuditDashboardService dashboard;
    private final AuditAlertService alerts;
    private final VerificationService verification;

    public AuditController(AuditQueryService query, IntegrityService integrity, CheckpointService checkpoints,
                           AccessLog accessLog, AuditDashboardService dashboard, AuditAlertService alerts,
                           VerificationService verification) {
        this.verification = verification;
        this.dashboard = dashboard;
        this.alerts = alerts;
        this.query = query;
        this.integrity = integrity;
        this.checkpoints = checkpoints;
        this.accessLog = accessLog;
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasAuthority('AUDIT_DASHBOARD')")
    @Operation(summary = "Counts for the last N days (default 7): per day, per module, top users, problems")
    public Dashboard dashboard(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "7") int days) {
        return dashboard.build(AuditAccess.of(jwt), days);
    }

    @GetMapping("/alerts")
    @PreAuthorize("hasAnyAuthority('AUDIT_DASHBOARD','AUDIT_ALERT_MANAGE')")
    @Operation(summary = "Alerts raised from the audit trail, open ones first")
    public AlertPage alerts(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String status,
                            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return alerts.list(AuditAccess.of(jwt), status, page, size);
    }

    public record AcknowledgeRequest(String note) { }

    @PostMapping("/alerts/{id}/acknowledge")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('AUDIT_ALERT_MANAGE')")
    @Operation(summary = "Mark an alert as looked at (it stays on record)")
    public void acknowledge(@PathVariable long id, @RequestBody(required = false) AcknowledgeRequest body,
                            @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        alerts.acknowledge(id, access, body == null ? null : body.note());
        accessLog.log(access.userId(), access.userName(), "ACK_ALERT", String.valueOf(id));
    }

    @GetMapping("/meta")
    @PreAuthorize(CAN_VIEW)
    @Operation(summary = "Values for the search filters")
    public MetaDto meta(@AuthenticationPrincipal Jwt jwt) {
        return query.meta(AuditAccess.of(jwt));
    }

    @GetMapping("/records")
    @PreAuthorize(CAN_VIEW)
    @Operation(summary = "Search the audit trail (newest first)")
    public PageDto<RecordDto> records(@AuthenticationPrincipal Jwt jwt,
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
                                      @RequestParam(required = false) String q,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "25") int size) {
        AuditAccess access = AuditAccess.of(jwt);
        PageDto<RecordDto> result = query.search(new Filter(from, to, module, action, entityType, entityId,
                actorUserId, outcome, sensitivity, branchId, correlationId, q), access, page, size);
        if (page == 0) {
            accessLog.log(access.userId(), access.userName(), "SEARCH", describe(module, action, entityType, entityId, actorUserId, q));
        }
        return result;
    }

    @GetMapping("/records/{id}")
    @PreAuthorize(CAN_VIEW)
    @Operation(summary = "One audit line with its before and after values and its hash")
    public RecordDto record(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        RecordDto r = query.detail(id, access);
        accessLog.log(access.userId(), access.userName(), "VIEW_RECORD", String.valueOf(id));
        return r;
    }

    @GetMapping("/records/{id}/related")
    @PreAuthorize(CAN_VIEW)
    @Operation(summary = "The same operation's other lines, and other lines on the same record, in time order")
    public RelatedDto related(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        return new RelatedDto(query.detail(id, access), query.related(id, access));
    }

    @GetMapping("/entities/{type}/{entityId}/history")
    @PreAuthorize(CAN_VIEW)
    @Operation(summary = "Everything that happened to one record, oldest first by paging backwards")
    public PageDto<RecordDto> history(@PathVariable String type, @PathVariable String entityId,
                                      @AuthenticationPrincipal Jwt jwt,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "50") int size) {
        AuditAccess access = AuditAccess.of(jwt);
        return query.search(new Filter(null, null, null, null, type, entityId, null, null, null, null, null, null),
                access, page, size);
    }

    @GetMapping("/integrity/verify")
    @PreAuthorize("hasAuthority('AUDIT_VERIFY')")
    @Operation(summary = "Re-check the whole chain and the sealed checkpoints")
    public IntegrityService.Result verify(@AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        IntegrityService.Result r = verification.run("MANUAL", access.userName());
        accessLog.log(access.userId(), access.userName(), "VERIFY", r.ok() ? "OK" : "BROKEN at " + r.firstBrokenSeq());
        return r;
    }

    @GetMapping("/integrity/checkpoints")
    @PreAuthorize("hasAuthority('AUDIT_VERIFY')")
    public List<Checkpoint> checkpoints() {
        return checkpoints.list(100);
    }

    @PostMapping("/integrity/checkpoints")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('AUDIT_VERIFY')")
    @Operation(summary = "Seal the chain now (this also happens every night)")
    public Checkpoint checkpoint(@AuthenticationPrincipal Jwt jwt) {
        AuditAccess access = AuditAccess.of(jwt);
        Checkpoint cp = checkpoints.take("MANUAL", access.userName());
        accessLog.log(access.userId(), access.userName(), "CHECKPOINT", cp == null ? "nothing to seal" : "seq " + cp.lastSeq());
        return cp;
    }

    private static String describe(String... parts) {
        StringBuilder sb = new StringBuilder();
        String[] names = {"module", "action", "entityType", "entityId", "actor", "q"};
        for (int i = 0; i < parts.length; i++) {
            if (parts[i] != null && !parts[i].isBlank()) {
                sb.append(names[i]).append('=').append(parts[i]).append(' ');
            }
        }
        return sb.toString().trim();
    }
}
