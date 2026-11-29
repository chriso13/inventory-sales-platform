package com.isp.audit.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * A checkpoint seals the chain up to a row: (last row, its hash, how many rows) signed with a key that is not in
 * the database. One copy stays in the database, one line is appended to a file that should live elsewhere.
 * Someone who rewrote the whole chain could not also forge the sealed hashes.
 */
@Service
public class CheckpointService {

    private static final Logger log = LoggerFactory.getLogger(CheckpointService.class);

    public record Checkpoint(long id, Instant takenAt, long lastSeq, String lastHash, long recordCount, String kind,
                             String takenBy, String signature) { }

    private final JdbcTemplate jdbc;
    private final String key;
    private final Path file;

    public CheckpointService(JdbcTemplate jdbc,
                             @Value("${audit.signing-key}") String key,
                             @Value("${audit.checkpoint-dir:./audit-checkpoints}") String dir) {
        this.jdbc = jdbc;
        if (key == null || key.isBlank()) {
            log.warn("AUDIT_SIGNING_KEY is not set: checkpoints are signed with the development key. Run deploy/upgrade-audit.sh.");
            this.key = "dev-audit-signing-key-change-me";
        } else {
            this.key = key;
        }
        this.file = Path.of(dir).resolve("checkpoints.log");
    }

    public String sign(long lastSeq, String lastHash, long count, Instant takenAt) {
        return AuditHasher.hmac(key, lastSeq + "|" + lastHash + "|" + count + "|" + takenAt);
    }

    @Scheduled(cron = "${audit.checkpoint-cron:0 5 0 * * *}")
    public void scheduled() {
        try {
            take("SCHEDULED", "system");
        } catch (RuntimeException e) {
            log.error("Scheduled audit checkpoint failed", e);
        }
    }

    /** @return the new checkpoint, or the latest one when nothing was added since. */
    @Transactional
    public Checkpoint take(String kind, String takenBy) {
        jdbc.execute("select pg_advisory_xact_lock(" + AuditWriter.CHAIN_LOCK + ")");
        var last = jdbc.queryForList("select seq, hash from audit_records order by seq desc limit 1");
        if (last.isEmpty()) {
            return null;
        }
        long lastSeq = ((Number) last.get(0).get("seq")).longValue();
        String lastHash = ((String) last.get(0).get("hash")).trim();
        List<Checkpoint> latest = list(1);
        if (!latest.isEmpty() && latest.get(0).lastSeq() == lastSeq) {
            return latest.get(0);
        }
        long count = jdbc.queryForObject("select count(*) from audit_records", Long.class);
        Instant takenAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        String signature = sign(lastSeq, lastHash, count, takenAt);
        Long id = jdbc.queryForObject("""
                insert into audit_checkpoints (taken_at, last_seq, last_hash, record_count, kind, taken_by, signature)
                values (?,?,?,?,?,?,?) returning id""", Long.class,
                Timestamp.from(takenAt), lastSeq, lastHash, count, kind, takenBy, signature);
        Checkpoint cp = new Checkpoint(id, takenAt, lastSeq, lastHash, count, kind, takenBy, signature);
        copyToFile(cp);
        return cp;
    }

    @Transactional(readOnly = true)
    public List<Checkpoint> list(int limit) {
        return jdbc.query("select * from audit_checkpoints order by id desc limit ?", (rs, i) -> new Checkpoint(
                rs.getLong("id"), rs.getTimestamp("taken_at").toInstant(), rs.getLong("last_seq"),
                rs.getString("last_hash").trim(), rs.getLong("record_count"), rs.getString("kind"),
                rs.getString("taken_by"), rs.getString("signature").trim()), limit);
    }

    private void copyToFile(Checkpoint cp) {
        try {
            Files.createDirectories(file.getParent());
            String line = cp.takenAt() + " seq=" + cp.lastSeq() + " count=" + cp.recordCount() + " hash=" + cp.lastHash()
                    + " sig=" + cp.signature() + " kind=" + cp.kind() + System.lineSeparator();
            Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.error("Checkpoint {} could not be copied to {}", cp.id(), file, e);
        }
    }
}
