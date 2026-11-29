package com.isp.audit.service;

import com.isp.audit.service.AuditQueryService.Filter;
import com.isp.common.web.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Saved exports that run by themselves (daily, weekly on Monday, monthly on the 1st) and keep their files here to
 * download. A report only ever shows what the person who saved it was allowed to see.
 */
@Service
public class AuditReportService {

    private static final Logger log = LoggerFactory.getLogger(AuditReportService.class);
    private static final Set<String> FREQUENCIES = Set.of("DAILY", "WEEKLY", "MONTHLY");
    private static final Set<String> FORMATS = Set.of("XLSX", "PDF", "CSV");
    private static final int KEEP_RUNS = 60;

    public record Request(String name, String frequency, String format, String module, String action, String outcome,
                          String sensitivity, String q) { }

    public record Def(long id, String name, String frequency, String format, String module, String action, String outcome,
                      String sensitivity, String q, List<String> levels, UUID branchId, String createdByName,
                      Instant createdAt, boolean active, Instant lastRunAt) { }

    public record Run(long id, long defId, Instant runAt, String kind, Instant periodFrom, Instant periodTo, String status,
                      int rowCount, boolean truncated, String fileName, long sizeBytes, String error) { }

    public record File(String fileName, String contentType, byte[] content) { }

    private final JdbcTemplate jdbc;
    private final AuditExportService exporter;
    private final ZoneId zone;

    public AuditReportService(JdbcTemplate jdbc, AuditExportService exporter,
                              @Value("${audit.reports.zone:America/New_York}") String zone) {
        this.jdbc = jdbc;
        this.exporter = exporter;
        this.zone = ZoneId.of(zone);
    }

    // ------------------------------------------------------------------ definitions
    public List<Def> list(AuditAccess access) {
        return jdbc.query("select * from audit_report_defs order by name", (rs, i) -> def(rs)).stream()
                .filter(d -> visible(d, access)).toList();
    }

    public Def create(Request r, AuditAccess access) {
        String frequency = upper(r.frequency());
        String format = upper(r.format());
        if (r.name() == null || r.name().isBlank() || !FREQUENCIES.contains(frequency) || !FORMATS.contains(format)
                || access.levels().isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.validation");
        }
        long id = jdbc.queryForObject("""
                insert into audit_report_defs (name, frequency, format, module, action, outcome, sensitivity, q, levels,
                  branch_id, created_by_id, created_by_name) values (?,?,?,?,?,?,?,?,?,?,?,?) returning id""", Long.class,
                r.name().trim(), frequency, format, blank(r.module()), blank(upper(r.action())), blank(upper(r.outcome())),
                blank(upper(r.sensitivity())), blank(r.q()), String.join(",", access.levels()), access.branchId(),
                access.userId(), access.userName());
        return find(id, access);
    }

    public Def setActive(long id, boolean active, AuditAccess access) {
        find(id, access);
        jdbc.update("update audit_report_defs set active = ? where id = ?", active, id);
        return find(id, access);
    }

    public void delete(long id, AuditAccess access) {
        find(id, access);
        jdbc.update("delete from audit_report_defs where id = ?", id);
    }

    // ------------------------------------------------------------------ running
    /** Run now for the current period so far (today, this week or this month until now). */
    public Run runNow(long id, AuditAccess access) {
        Def d = find(id, access);
        LocalDate today = LocalDate.now(zone);
        LocalDate start = switch (d.frequency()) {
            case "WEEKLY" -> today.with(DayOfWeek.MONDAY);
            case "MONTHLY" -> today.withDayOfMonth(1);
            default -> today;
        };
        return generate(d, "MANUAL", start.atStartOfDay(zone).toInstant(), Instant.now(), access.userName());
    }

    @Scheduled(cron = "${audit.reports.cron:0 15 1 * * *}", zone = "${audit.reports.zone:America/New_York}")
    public void scheduled() {
        LocalDate today = LocalDate.now(zone);
        for (Def d : jdbc.query("select * from audit_report_defs where active order by id", (rs, i) -> def(rs))) {
            try {
                LocalDate from;
                LocalDate to;
                switch (d.frequency()) {
                    case "WEEKLY" -> {
                        if (today.getDayOfWeek() != DayOfWeek.MONDAY) {
                            continue;
                        }
                        from = today.minusWeeks(1);
                        to = today;
                    }
                    case "MONTHLY" -> {
                        if (today.getDayOfMonth() != 1) {
                            continue;
                        }
                        from = today.minusMonths(1);
                        to = today;
                    }
                    default -> {
                        from = today.minusDays(1);
                        to = today;
                    }
                }
                Instant start = from.atStartOfDay(zone).toInstant();
                Long done = jdbc.queryForObject("select count(*) from audit_report_runs where def_id = ? and kind = 'SCHEDULED' and period_from = ?",
                        Long.class, d.id(), Timestamp.from(start));
                if (done != null && done > 0) {
                    continue;
                }
                generate(d, "SCHEDULED", start, to.atStartOfDay(zone).toInstant(), "system");
            } catch (RuntimeException e) {
                log.error("Scheduled audit report {} failed", d.id(), e);
            }
        }
    }

    private Run generate(Def d, String kind, Instant from, Instant to, String by) {
        AuditAccess as = new AuditAccess(d.levels(), d.branchId(), null, by);
        Filter f = new Filter(from, to, d.module(), d.action(), null, null, null, d.outcome(), d.sensitivity(), null, null, d.q());
        long runId;
        try {
            AuditExportService.Output out = exporter.build(f, as, d.format(), zone, d.name());
            runId = jdbc.queryForObject("""
                    insert into audit_report_runs (def_id, kind, period_from, period_to, status, row_count, truncated, file_name,
                      content_type, size_bytes, content) values (?,?,?,?, 'OK', ?,?,?,?,?,?) returning id""", Long.class,
                    d.id(), kind, Timestamp.from(from), Timestamp.from(to), out.rows(), out.truncated(), out.fileName(),
                    out.contentType(), out.bytes().length, out.bytes());
        } catch (RuntimeException e) {
            log.error("Audit report {} could not be built", d.id(), e);
            runId = jdbc.queryForObject("""
                    insert into audit_report_runs (def_id, kind, period_from, period_to, status, error)
                    values (?,?,?,?, 'FAILED', ?) returning id""", Long.class, d.id(), kind, Timestamp.from(from),
                    Timestamp.from(to), String.valueOf(e.getMessage()));
        }
        jdbc.update("update audit_report_defs set last_run_at = now() where id = ?", d.id());
        jdbc.update("""
                delete from audit_report_runs where def_id = ? and id not in
                  (select id from audit_report_runs where def_id = ? order by id desc limit ?)""", d.id(), d.id(), KEEP_RUNS);
        final long created = runId;
        return runs(d.id(), 100).stream().filter(r -> r.id() == created).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------ reading
    public List<Run> runs(long defId, int limit) {
        return jdbc.query("""
                select id, def_id, run_at, kind, period_from, period_to, status, row_count, truncated, file_name, size_bytes, error
                from audit_report_runs where def_id = ? order by id desc limit ?""", (rs, i) -> new Run(rs.getLong("id"),
                rs.getLong("def_id"), rs.getTimestamp("run_at").toInstant(), rs.getString("kind"),
                rs.getTimestamp("period_from").toInstant(), rs.getTimestamp("period_to").toInstant(), rs.getString("status"),
                rs.getInt("row_count"), rs.getBoolean("truncated"), rs.getString("file_name"), rs.getLong("size_bytes"),
                rs.getString("error")), defId, Math.min(Math.max(limit, 1), 100));
    }

    public List<Run> runs(long defId, AuditAccess access, int limit) {
        find(defId, access);
        return runs(defId, limit);
    }

    public File download(long runId, AuditAccess access) {
        List<Long> defs = jdbc.queryForList("select def_id from audit_report_runs where id = ?", Long.class, runId);
        if (defs.isEmpty()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.not_found");
        }
        find(defs.get(0), access);
        File file = jdbc.query("select file_name, content_type, content from audit_report_runs where id = ? and status = 'OK'",
                rs -> rs.next() ? new File(rs.getString(1), rs.getString(2), rs.getBytes(3)) : null, runId);
        if (file == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.not_found");
        }
        return file;
    }

    // ------------------------------------------------------------------ helpers
    private Def find(long id, AuditAccess access) {
        List<Def> found = jdbc.query("select * from audit_report_defs where id = ?", (rs, i) -> def(rs), id);
        if (found.isEmpty() || !visible(found.get(0), access)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.not_found");
        }
        return found.get(0);
    }

    /** The caller must be allowed to see everything the report shows (every level, and its branch). */
    private static boolean visible(Def d, AuditAccess access) {
        boolean levels = access.levels().containsAll(d.levels());
        boolean branch = access.branchId() == null || access.branchId().equals(d.branchId());
        return levels && branch;
    }

    private static Def def(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Def(rs.getLong("id"), rs.getString("name"), rs.getString("frequency"), rs.getString("format"),
                rs.getString("module"), rs.getString("action"), rs.getString("outcome"), rs.getString("sensitivity"),
                rs.getString("q"), Arrays.asList(rs.getString("levels").split(",")), rs.getObject("branch_id", UUID.class),
                rs.getString("created_by_name"), rs.getTimestamp("created_at").toInstant(), rs.getBoolean("active"),
                rs.getTimestamp("last_run_at") == null ? null : rs.getTimestamp("last_run_at").toInstant());
    }

    private static String upper(String s) {
        return s == null ? null : s.trim().toUpperCase(Locale.ROOT);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
