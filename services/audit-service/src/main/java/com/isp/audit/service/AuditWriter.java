package com.isp.audit.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.isp.messaging.Events;
import com.isp.messaging.audit.AuditEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The only place that writes audit rows. One writer at a time (an advisory lock), so every row links to the
 * row that really came before it.
 */
@Service
public class AuditWriter {

    /** Shared with the checkpoint service, which also needs a still chain. */
    public static final long CHAIN_LOCK = 947001L;

    private static final Set<String> OUTCOMES = Set.of("SUCCESS", "FAILURE", "DENIED");
    private static final Set<String> LEVELS = Set.of("GENERAL", "INVENTORY", "FINANCIAL", "SECURITY");
    private static final ObjectMapper CANONICAL = Events.MAPPER.copy()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    private final JdbcTemplate jdbc;

    public AuditWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false when this event was already written (Kafka delivers at least once). */
    @Transactional
    public boolean append(UUID eventId, AuditEvent e) {
        AuditFields f = normalise(eventId, e);
        jdbc.execute("select pg_advisory_xact_lock(" + CHAIN_LOCK + ")");
        Integer seen = jdbc.queryForObject("select count(*) from audit_records where event_id = ?", Integer.class, eventId);
        if (seen != null && seen > 0) {
            return false;
        }
        List<String> last = jdbc.queryForList("select hash from audit_records order by seq desc limit 1", String.class);
        String prev = last.isEmpty() ? AuditHasher.GENESIS : last.get(0).trim();
        String hash = AuditHasher.hash(prev, f);
        jdbc.update("""
                insert into audit_records (event_id, occurred_at, service, module, action, entity_type, entity_id,
                  entity_label, outcome, sensitivity, actor_user_id, actor_name, branch_id, ip_address, correlation_id,
                  caused_by, reason, summary, before_json, after_json, metadata_json, prev_hash, hash)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                f.eventId(), Timestamp.from(f.occurredAt()), f.service(), f.module(), f.action(), f.entityType(),
                f.entityId(), f.entityLabel(), f.outcome(), f.sensitivity(), f.actorUserId(), f.actorName(),
                f.branchId(), f.ipAddress(), f.correlationId(), f.causedBy(), f.reason(), f.summary(),
                f.beforeJson(), f.afterJson(), f.metadataJson(), prev, hash);
        return true;
    }

    static AuditFields normalise(UUID eventId, AuditEvent e) {
        String module = upper(clip(e.module(), 40));
        String action = upper(clip(e.action(), 60));
        if (module == null || action == null) {
            throw new IllegalArgumentException("module and action are required");
        }
        String outcome = upper(e.outcome());
        String level = upper(e.sensitivity());
        Instant at = (e.occurredAt() == null ? Instant.now() : e.occurredAt()).truncatedTo(ChronoUnit.MICROS);
        return new AuditFields(eventId, at, clip(e.service(), 60), module, action, clip(e.entityType(), 60),
                clip(e.entityId(), 100), clip(e.entityLabel(), 200), OUTCOMES.contains(outcome) ? outcome : "SUCCESS",
                LEVELS.contains(level) ? level : "GENERAL", clip(e.actorUserId(), 100), clip(e.actorName(), 200),
                e.branchId(), clip(e.ipAddress(), 64), clip(e.correlationId(), 100), e.causedBy(),
                clip(e.reason(), 1000), clip(e.summary(), 1000), json(e.before()), json(e.after()), json(e.metadata()));
    }

    private static String json(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        try {
            return CANONICAL.writeValueAsString(map);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("details cannot be written as JSON", ex);
        }
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.strip();
        if (t.isEmpty()) {
            return null;
        }
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String upper(String s) {
        return s == null ? null : s.toUpperCase(Locale.ROOT);
    }
}
