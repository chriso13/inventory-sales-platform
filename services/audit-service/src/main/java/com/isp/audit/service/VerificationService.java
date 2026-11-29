package com.isp.audit.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Runs the full chain check every night and keeps the history. A failed check raises a critical alert, so a broken
 * chain is noticed the next morning instead of whenever someone happens to open the integrity page.
 */
@Service
public class VerificationService {

    private static final Logger log = LoggerFactory.getLogger(VerificationService.class);

    public record Run(long id, Instant runAt, String kind, String runBy, boolean ok, long checked, Long firstBrokenSeq,
                      String problems, long durationMs) { }

    private final IntegrityService integrity;
    private final AuditSettingsService settings;
    private final JdbcTemplate jdbc;

    public VerificationService(IntegrityService integrity, AuditSettingsService settings, JdbcTemplate jdbc) {
        this.integrity = integrity;
        this.settings = settings;
        this.jdbc = jdbc;
    }

    @Scheduled(cron = "${audit.verify-cron:0 30 0 * * *}")
    public void scheduled() {
        try {
            if (settings.get().nightlyVerify()) {
                run("SCHEDULED", "system");
            }
        } catch (RuntimeException e) {
            log.error("Scheduled audit verification failed to run", e);
        }
    }

    /** Checks the chain, records the outcome, and raises an alert when something is wrong. */
    public IntegrityService.Result run(String kind, String by) {
        long started = System.currentTimeMillis();
        IntegrityService.Result r = integrity.verify();
        long took = System.currentTimeMillis() - started;
        String problems = r.problems().isEmpty() ? null : String.join("\n", r.problems());
        jdbc.update("""
                insert into audit_verification_runs (kind, run_by, ok, checked, first_broken_seq, problems, duration_ms)
                values (?,?,?,?,?,?,?)""", kind, by, r.ok(), r.checked(), r.firstBrokenSeq(), clip(problems, 4000), took);
        if (!r.ok()) {
            log.error("AUDIT INTEGRITY CHECK FAILED ({}): {}", kind, problems);
            String first = r.problems().get(0);
            jdbc.update("""
                    insert into audit_alerts (rule, severity, sensitivity, title, detail, first_seq, last_seq, occurrences, dedupe_key)
                    values ('CHAIN_BROKEN','CRITICAL','SECURITY',?,?,?,?,1,?)
                    on conflict (dedupe_key) do update set detail = excluded.detail""",
                    "The audit trail failed its integrity check", clip(first, 1000), r.firstBrokenSeq(), r.firstBrokenSeq(),
                    "CHAIN_BROKEN:" + LocalDate.now(ZoneOffset.UTC) + ":" + r.firstBrokenSeq());
        }
        return r;
    }

    public List<Run> recent(int limit) {
        return jdbc.query("select * from audit_verification_runs order by id desc limit ?", (rs, i) -> new Run(
                rs.getLong("id"), rs.getTimestamp("run_at").toInstant(), rs.getString("kind"), rs.getString("run_by"),
                rs.getBoolean("ok"), rs.getLong("checked"), (Long) rs.getObject("first_broken_seq"),
                rs.getString("problems"), rs.getLong("duration_ms")), Math.min(Math.max(limit, 1), 200));
    }

    private static String clip(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
