package com.isp.audit.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.isp.common.web.BusinessException;
import com.isp.messaging.Events;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSetMetaData;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

/**
 * Seals old lines into one compressed file per calendar month, with the hash of every line and the SHA-256 of the
 * file. The lines stay in the database: nothing is ever deleted, so the chain and its checkpoints stay whole.
 */
@Service
public class ArchiveService {

    private static final Logger log = LoggerFactory.getLogger(ArchiveService.class);

    public record Archive(long id, String month, Instant createdAt, String createdBy, long firstSeq, long lastSeq,
                          long rowCount, String firstPrevHash, String lastHash, String sha256, long sizeBytes) { }

    public record Download(String fileName, byte[] content) { }

    private final JdbcTemplate jdbc;
    private final AuditSettingsService settings;
    private final Path dir;

    public ArchiveService(JdbcTemplate jdbc, AuditSettingsService settings,
                          @Value("${audit.archive-dir:./audit-archives}") String dir) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.dir = Path.of(dir);
    }

    @Scheduled(cron = "${audit.archive-cron:0 10 2 * * *}")
    public void scheduled() {
        try {
            int months = settings.get().archiveAfterMonths();
            if (months > 0) {
                runDue("system");
            }
        } catch (RuntimeException e) {
            log.error("Scheduled audit archive failed", e);
        }
    }

    /** Archives every full month older than the setting that has no archive yet. @return how many were made. */
    public int runDue(String by) {
        int after = settings.get().archiveAfterMonths();
        if (after <= 0) {
            return 0;
        }
        YearMonth newest = YearMonth.now(ZoneOffset.UTC).minusMonths(after);   // months before this one are due
        Instant cutoff = newest.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        List<String> months = jdbc.queryForList("""
                select distinct to_char(recorded_at at time zone 'UTC', 'YYYY-MM') m from audit_records
                where recorded_at < ? order by 1""", String.class, Timestamp.from(cutoff));
        int made = 0;
        for (String m : months) {
            if (jdbc.queryForObject("select count(*) from audit_archives where month = ?", Long.class, m) == 0) {
                archiveMonth(YearMonth.parse(m), by);
                made++;
            }
        }
        if (made > 0) {
            settings.archiveRan(Instant.now());
        }
        return made;
    }

    /** One month on request (never the current month, which is still filling). */
    public Archive archiveMonth(YearMonth month, String by) {
        if (!month.isBefore(YearMonth.now(ZoneOffset.UTC))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.audit_month_open");
        }
        Long existing = jdbc.queryForObject("select count(*) from audit_archives where month = ?", Long.class, month.toString());
        if (existing != null && existing > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.audit_archive_exists");
        }
        Timestamp from = Timestamp.from(month.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC));
        Timestamp to = Timestamp.from(month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        long[] seqs = {Long.MAX_VALUE, 0, 0};          // first, last, count
        String[] hashes = {null, null};                // prev_hash of the first line, hash of the last
        try (GZIPOutputStream gz = new GZIPOutputStream(new DigestOutputStream(bytes, sha))) {
            jdbc.query("select * from audit_records where recorded_at >= ? and recorded_at < ? order by seq", rs -> {
                ResultSetMetaData md = rs.getMetaData();
                ObjectNode line = Events.MAPPER.createObjectNode();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    Object v = rs.getObject(i);
                    String name = md.getColumnLabel(i);
                    if (v == null) {
                        line.putNull(name);
                    } else if (v instanceof Timestamp t) {
                        line.put(name, t.toInstant().toString());
                    } else if (v instanceof Long l) {
                        line.put(name, l);
                    } else if (v instanceof Integer n) {
                        line.put(name, n);
                    } else if (v instanceof UUID u) {
                        line.put(name, u.toString());
                    } else {
                        line.put(name, v.toString().trim());
                    }
                }
                long seq = rs.getLong("seq");
                if (seqs[2] == 0) {
                    seqs[0] = seq;
                    hashes[0] = rs.getString("prev_hash").trim();
                }
                seqs[1] = seq;
                seqs[2]++;
                hashes[1] = rs.getString("hash").trim();
                try {
                    gz.write((Events.MAPPER.writeValueAsString(line) + "\n").getBytes(StandardCharsets.UTF_8));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }, from, to);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (seqs[2] == 0) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.audit_month_empty");
        }
        byte[] content = bytes.toByteArray();
        String digest = HexFormat.of().formatHex(sha.digest());
        long id = jdbc.queryForObject("""
                insert into audit_archives (month, created_by, first_seq, last_seq, row_count, first_prev_hash, last_hash,
                  sha256, size_bytes, content) values (?,?,?,?,?,?,?,?,?,?) returning id""", Long.class,
                month.toString(), by, seqs[0], seqs[1], seqs[2], hashes[0], hashes[1], digest, content.length, content);
        copyToDisk(month.toString(), content, digest);
        log.info("Audit archive {} sealed: {} lines, sha256 {}", month, seqs[2], digest);
        return get(id);
    }

    public List<Archive> list() {
        return jdbc.query("""
                select id, month, created_at, created_by, first_seq, last_seq, row_count, first_prev_hash, last_hash,
                       sha256, size_bytes from audit_archives order by month desc""", (rs, i) -> map(rs));
    }

    public Archive get(long id) {
        List<Archive> found = jdbc.query("""
                select id, month, created_at, created_by, first_seq, last_seq, row_count, first_prev_hash, last_hash,
                       sha256, size_bytes from audit_archives where id = ?""", (rs, i) -> map(rs), id);
        if (found.isEmpty()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.not_found");
        }
        return found.get(0);
    }

    public Download download(long id) {
        Archive a = get(id);
        byte[] content = jdbc.queryForObject("select content from audit_archives where id = ?", byte[].class, id);
        return new Download("audit-archive-" + a.month() + ".jsonl.gz", content);
    }

    private static Archive map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Archive(rs.getLong("id"), rs.getString("month"), rs.getTimestamp("created_at").toInstant(),
                rs.getString("created_by"), rs.getLong("first_seq"), rs.getLong("last_seq"), rs.getLong("row_count"),
                rs.getString("first_prev_hash").trim(), rs.getString("last_hash").trim(), rs.getString("sha256").trim(),
                rs.getLong("size_bytes"));
    }

    /** A second copy next to the checkpoint log, which should live on another disk. */
    private void copyToDisk(String month, byte[] content, String digest) {
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve("audit-archive-" + month + ".jsonl.gz"), content);
            Files.writeString(dir.resolve("audit-archive-" + month + ".sha256"), digest + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Archive {} could not be copied to {}", month, dir, e);
        }
    }
}
