package com.isp.audit.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Re-reads the whole chain and checks every link, then checks the sealed checkpoints against it. */
@Service
public class IntegrityService {

    private static final int BATCH = 2000;

    public record Result(boolean ok, long checked, Long firstBrokenSeq, List<String> problems, int checkpointsChecked,
                         Instant verifiedAt) { }

    private final JdbcTemplate jdbc;
    private final CheckpointService checkpoints;

    public IntegrityService(JdbcTemplate jdbc, CheckpointService checkpoints) {
        this.jdbc = jdbc;
        this.checkpoints = checkpoints;
    }

    public Result verify() {
        List<String> problems = new ArrayList<>();
        Long firstBroken = null;
        long checked = 0;
        long after = 0;
        String prev = AuditHasher.GENESIS;
        while (true) {
            List<Row> rows = jdbc.query("select * from audit_records where seq > ? order by seq limit ?",
                    (rs, i) -> new Row(rs.getLong("seq"), rs.getString("prev_hash").trim(), rs.getString("hash").trim(),
                            new AuditFields(rs.getObject("event_id", UUID.class), rs.getTimestamp("occurred_at").toInstant(),
                                    rs.getString("service"), rs.getString("module"), rs.getString("action"),
                                    rs.getString("entity_type"), rs.getString("entity_id"), rs.getString("entity_label"),
                                    rs.getString("outcome"), rs.getString("sensitivity"), rs.getString("actor_user_id"),
                                    rs.getString("actor_name"), rs.getObject("branch_id", UUID.class),
                                    rs.getString("ip_address"), rs.getString("correlation_id"),
                                    rs.getObject("caused_by", UUID.class), rs.getString("reason"), rs.getString("summary"),
                                    rs.getString("before_json"), rs.getString("after_json"), rs.getString("metadata_json"))),
                    after, BATCH);
            if (rows.isEmpty()) {
                break;
            }
            for (Row r : rows) {
                checked++;
                if (firstBroken == null) {
                    if (!r.prevHash().equals(prev)) {
                        firstBroken = r.seq();
                        problems.add("Row " + r.seq() + " does not follow the row before it (a row was removed, added or moved).");
                    } else if (!AuditHasher.hash(prev, r.fields()).equals(r.hash())) {
                        firstBroken = r.seq();
                        problems.add("Row " + r.seq() + " was changed after it was written.");
                    }
                }
                prev = r.hash();
                after = r.seq();
            }
        }
        int sealed = 0;
        for (CheckpointService.Checkpoint cp : checkpoints.list(1000)) {
            sealed++;
            if (!cp.signature().equals(checkpoints.sign(cp.lastSeq(), cp.lastHash(), cp.recordCount(), cp.takenAt()))) {
                problems.add("Checkpoint " + cp.id() + " has a wrong signature (the checkpoint itself was altered or the signing key changed).");
                continue;
            }
            List<String> hash = jdbc.queryForList("select hash from audit_records where seq = ?", String.class, cp.lastSeq());
            if (hash.isEmpty()) {
                problems.add("Checkpoint " + cp.id() + " refers to row " + cp.lastSeq() + ", which no longer exists.");
            } else if (!hash.get(0).trim().equals(cp.lastHash())) {
                problems.add("Row " + cp.lastSeq() + " no longer matches the hash sealed in checkpoint " + cp.id() + ".");
            }
            Long upTo = jdbc.queryForObject("select count(*) from audit_records where seq <= ?", Long.class, cp.lastSeq());
            if (upTo != null && upTo < cp.recordCount()) {
                problems.add("Checkpoint " + cp.id() + " sealed " + cp.recordCount() + " rows but only " + upTo + " remain.");
            }
        }
        return new Result(problems.isEmpty(), checked, firstBroken, problems, sealed, Instant.now());
    }

    private record Row(long seq, String prevHash, String hash, AuditFields fields) { }
}
