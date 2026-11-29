package com.isp.audit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.isp.common.web.BusinessException;
import com.isp.messaging.Events;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Looks at new audit lines every half minute and raises an alert when one of the rules matches. An alert never
 * changes an audit line; it points at them. The same situation raises one alert, not one per line.
 */
@Service
public class AuditAlertService {

    private static final Logger log = LoggerFactory.getLogger(AuditAlertService.class);

    public record Alert(long id, Instant createdAt, String rule, String severity, String sensitivity, String title,
                        String detail, String actorUserId, String actorName, UUID branchId, Long firstSeq, Long lastSeq,
                        int occurrences, String status, String ackBy, Instant ackAt, String ackNote) { }

    public record AlertPage(List<Alert> content, int number, int size, long totalElements, int totalPages) { }

    /** Money problems that need somebody to act, whoever caused them. */
    private static final Set<String> MONEY_PROBLEMS = Set.of("COMMIT_FAILED", "REFUND_FAILED", "PAYMENT_GATEWAY_ERROR",
            "REFUND_GATEWAY_ERROR", "RETURN_REFUSED");

    private record Row(long seq, Instant at, String module, String action, String outcome, String sensitivity,
                       String actorId, String actorName, UUID branchId, String ip, String label, String summary,
                       String reason, JsonNode after) { }

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final TransactionTemplate tx;
    private final int failureLimit;
    private final int deniedLimit;
    private final int windowMinutes;
    private final int stockLimit;

    public AuditAlertService(JdbcTemplate jdbc, NamedParameterJdbcTemplate named, TransactionTemplate tx,
                             @Value("${audit.alerts.login-failures:5}") int failureLimit,
                             @Value("${audit.alerts.denied-burst:5}") int deniedLimit,
                             @Value("${audit.alerts.window-minutes:10}") int windowMinutes,
                             @Value("${audit.alerts.large-stock-change:50}") int stockLimit) {
        this.jdbc = jdbc;
        this.named = named;
        this.tx = tx;
        this.failureLimit = failureLimit;
        this.deniedLimit = deniedLimit;
        this.windowMinutes = windowMinutes;
        this.stockLimit = stockLimit;
    }

    // ------------------------------------------------------------------ scanning
    @Scheduled(fixedDelayString = "${audit.alerts.scan-ms:30000}", initialDelayString = "${audit.alerts.initial-delay-ms:20000}")
    public void scheduled() {
        try {
            Integer looked;
            do {
                looked = tx.execute(status -> scan());      // one transaction per batch of 500 lines
            } while (looked != null && looked == 500);
        } catch (RuntimeException e) {
            log.warn("Audit alert scan failed, will retry: {}", e.toString());
        }
    }

    /** @return how many lines were looked at */
    @Transactional
    public int scan() {
        Long last = jdbc.queryForObject("select last_seq from audit_alert_state where id = 1 for update", Long.class);
        long from = last == null ? 0 : last;
        List<Row> rows = jdbc.query("select seq, occurred_at, module, action, outcome, sensitivity, actor_user_id, actor_name, "
                + "branch_id, ip_address, entity_label, summary, reason, after_json from audit_records where seq > ? "
                + "order by seq limit 500", (rs, i) -> new Row(rs.getLong("seq"), rs.getTimestamp("occurred_at").toInstant(),
                rs.getString("module"), rs.getString("action"), rs.getString("outcome"), rs.getString("sensitivity"),
                rs.getString("actor_user_id"), rs.getString("actor_name"), rs.getObject("branch_id", UUID.class),
                rs.getString("ip_address"), rs.getString("entity_label"), rs.getString("summary"), rs.getString("reason"),
                json(rs.getString("after_json"))), from);
        for (Row r : rows) {
            evaluate(r);
        }
        if (!rows.isEmpty()) {
            jdbc.update("update audit_alert_state set last_seq = ? where id = 1", rows.get(rows.size() - 1).seq());
        }
        return rows.size();
    }

    private void evaluate(Row r) {
        switch (r.module() + "." + r.action()) {
            case "AUTH.LOGIN_FAILED", "AUTH.LOGIN_DENIED" -> repeatedSignInFailures(r);
            default -> { }
        }
        if ("ACCESS_DENIED".equals(r.action())) {
            deniedBurst(r);
        }
        if ("INVENTORY".equals(r.module()) && Set.of("ADJUSTMENT", "CASE_ADJUSTMENT", "STOCK_OUT").contains(r.action())) {
            long size = Math.max(Math.abs(longOf(r.after(), "delta")), Math.abs(longOf(r.after(), "quantity")));
            if (size >= stockLimit) {
                raise("LARGE_STOCK_CHANGE", "WARNING", "INVENTORY", "Large stock change: " + r.label(),
                        r.summary() + " (" + size + " units)", r, "STK|" + r.seq(), 1);
            }
        }
        if ("INVENTORY".equals(r.module()) && "TRANSFER_RECEIVED".equals(r.action()) && "FAILURE".equals(r.outcome())) {
            raise("TRANSFER_SHORTAGE", "WARNING", "INVENTORY", "Transfer arrived short: " + r.label(),
                    r.reason(), r, "TRF|" + r.seq(), 1);
        }
        if ("REGISTER".equals(r.module()) && "SHIFT_CLOSED".equals(r.action()) && bool(r.after(), "reviewRequired")) {
            raise("REGISTER_VARIANCE", "WARNING", "FINANCIAL", "Cash drawer variance: " + r.label(),
                    r.summary(), r, "REG|" + r.seq(), 1);
        }
        if ("PRODUCT".equals(r.module()) && "PRICE_CHANGED".equals(r.action())) {
            BigDecimal sell = decimal(r.after(), "sellingPrice");
            BigDecimal buy = decimal(r.after(), "purchasePrice");
            if (sell != null && buy != null && sell.compareTo(buy) < 0) {
                raise("SELLING_BELOW_COST", "WARNING", "FINANCIAL", "Selling below cost: " + r.label(),
                        "Selling price " + sell + " is under the purchase price " + buy, r, "PRC|" + r.seq(), 1);
            }
        }
        if ("FINANCIAL".equals(r.sensitivity()) && MONEY_PROBLEMS.contains(r.action())) {
            raise("MONEY_PROBLEM", "CRITICAL", "FINANCIAL", "Needs attention: " + r.action().replace('_', ' ').toLowerCase()
                    + " on " + r.label(), r.summary() + (r.reason() == null ? "" : " - " + r.reason()), r,
                    "MONEY|" + r.seq(), 1);
        }
    }

    private void repeatedSignInFailures(Row r) {
        boolean byIp = r.ip() != null;
        String column = byIp ? "ip_address" : "actor_name";
        String key = byIp ? r.ip() : r.actorName();
        if (key == null) {
            return;
        }
        Long n = jdbc.queryForObject("select count(*) from audit_records where module = 'AUTH' and action in "
                + "('LOGIN_FAILED','LOGIN_DENIED') and " + column + " = ? and occurred_at > ? and occurred_at <= ?",
                Long.class, key, Timestamp.from(r.at().minus(windowMinutes, ChronoUnit.MINUTES)), Timestamp.from(r.at()));
        if (n != null && n >= failureLimit) {
            raise("REPEATED_SIGN_IN_FAILURES", n >= failureLimit * 2L ? "CRITICAL" : "WARNING", "SECURITY",
                    "Repeated failed sign-ins from " + (byIp ? "address " : "user ") + key,
                    n + " failed or refused sign-ins within " + windowMinutes + " minutes", r,
                    "LOGIN|" + key + "|" + bucket(r.at()), n.intValue());
        }
    }

    private void deniedBurst(Row r) {
        String who = r.actorId() != null ? r.actorId() : r.ip();
        if (who == null) {
            return;
        }
        String column = r.actorId() != null ? "actor_user_id" : "ip_address";
        Long n = jdbc.queryForObject("select count(*) from audit_records where action = 'ACCESS_DENIED' and " + column
                + " = ? and occurred_at > ? and occurred_at <= ?", Long.class, who,
                Timestamp.from(r.at().minus(windowMinutes, ChronoUnit.MINUTES)), Timestamp.from(r.at()));
        if (n != null && n >= deniedLimit) {
            raise("ACCESS_DENIED_BURST", "WARNING", "SECURITY",
                    "Many refused actions by " + (r.actorName() == null ? who : r.actorName()),
                    n + " refused requests within " + windowMinutes + " minutes", r, "DENY|" + who + "|" + bucket(r.at()),
                    n.intValue());
        }
    }

    private void raise(String rule, String severity, String level, String title, String detail, Row r, String dedupe,
                       int occurrences) {
        jdbc.update("""
                insert into audit_alerts (rule, severity, sensitivity, title, detail, actor_user_id, actor_name, branch_id,
                  first_seq, last_seq, occurrences, dedupe_key)
                values (?,?,?,?,?,?,?,?,?,?,?,?)
                on conflict (dedupe_key) do update set last_seq = excluded.last_seq,
                  occurrences = greatest(audit_alerts.occurrences, excluded.occurrences), detail = excluded.detail,
                  severity = case when audit_alerts.severity = 'CRITICAL' then 'CRITICAL' else excluded.severity end""",
                rule, severity, level, clip(title, 300), clip(detail, 1000), r.actorId(), r.actorName(), r.branchId(),
                r.seq(), r.seq(), occurrences, dedupe);
    }

    private static long bucket(Instant at) {
        return at.getEpochSecond() / 1800;    // one alert per half hour for the same situation
    }

    // ------------------------------------------------------------------ reading and acknowledging
    @Transactional(readOnly = true)
    public AlertPage list(AuditAccess access, String status, int page, int size) {
        int pageSize = Math.min(Math.max(size, 1), 100);
        int pageNo = Math.max(page, 0);
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = visible(access, p);
        if (status != null && !status.isBlank()) {
            where += " and status = :status";
            p.addValue("status", status.trim().toUpperCase());
        }
        Long total = named.queryForObject("select count(*) from audit_alerts " + where, p, Long.class);
        p.addValue("limit", pageSize).addValue("offset", (long) pageNo * pageSize);
        List<Alert> rows = named.query("select * from audit_alerts " + where
                + " order by (status = 'OPEN') desc, created_at desc, id desc limit :limit offset :offset", p, (rs, i) ->
                new Alert(rs.getLong("id"), rs.getTimestamp("created_at").toInstant(), rs.getString("rule"),
                        rs.getString("severity"), rs.getString("sensitivity"), rs.getString("title"),
                        rs.getString("detail"), rs.getString("actor_user_id"), rs.getString("actor_name"),
                        rs.getObject("branch_id", UUID.class), (Long) rs.getObject("first_seq"),
                        (Long) rs.getObject("last_seq"), rs.getInt("occurrences"), rs.getString("status"),
                        rs.getString("ack_by"), rs.getTimestamp("ack_at") == null ? null : rs.getTimestamp("ack_at").toInstant(),
                        rs.getString("ack_note")));
        long count = total == null ? 0 : total;
        return new AlertPage(rows, pageNo, pageSize, count, (int) Math.ceil(count / (double) pageSize));
    }

    @Transactional(readOnly = true)
    public long openCount(AuditAccess access) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        Long n = named.queryForObject("select count(*) from audit_alerts " + visible(access, p) + " and status = 'OPEN'", p,
                Long.class);
        return n == null ? 0 : n;
    }

    @Transactional
    public void acknowledge(long id, AuditAccess access, String note) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", id);
        String where = visible(access, p) + " and id = :id and status = 'OPEN'";
        p.addValue("by", access.userName()).addValue("note", note == null || note.isBlank() ? null : note.trim());
        int n = named.update("update audit_alerts set status = 'ACKNOWLEDGED', ack_by = :by, ack_at = now(), ack_note = :note "
                + where, p);
        if (n == 0) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.not_found");
        }
    }

    private static String visible(AuditAccess access, MapSqlParameterSource p) {
        if (access.levels().isEmpty()) {
            return " where false ";
        }
        String w = " where sensitivity in (:levels)";
        p.addValue("levels", access.levels());
        if (access.branchId() != null) {
            w += " and branch_id = :myBranch";
            p.addValue("myBranch", access.branchId());
        }
        return w;
    }

    // ------------------------------------------------------------------ small helpers
    private static JsonNode json(String text) {
        if (text == null) {
            return null;
        }
        try {
            return Events.MAPPER.readTree(text);
        } catch (Exception e) {
            return null;
        }
    }

    private static long longOf(JsonNode n, String key) {
        return n != null && n.hasNonNull(key) && n.get(key).canConvertToLong() ? n.get(key).asLong() : 0;
    }

    private static boolean bool(JsonNode n, String key) {
        return n != null && n.hasNonNull(key) && n.get(key).asBoolean(false);
    }

    private static BigDecimal decimal(JsonNode n, String key) {
        if (n == null || !n.hasNonNull(key)) {
            return null;
        }
        try {
            return new BigDecimal(n.get(key).asText());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String clip(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
