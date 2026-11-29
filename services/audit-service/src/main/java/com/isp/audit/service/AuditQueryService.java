package com.isp.audit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.isp.audit.web.Dtos.MetaDto;
import com.isp.audit.web.Dtos.PageDto;
import com.isp.audit.web.Dtos.RecordDto;
import com.isp.common.web.BusinessException;
import com.isp.messaging.Events;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Reads only: search, detail, related lines and history. Every query is limited to what the caller may see. */
@Service
public class AuditQueryService {

    public record Filter(Instant from, Instant to, String module, String action, String entityType, String entityId,
                         String actorUserId, String outcome, String sensitivity, UUID branchId, String correlationId,
                         String q) { }

    private static final String COLUMNS = "seq, event_id, occurred_at, service, module, action, entity_type, entity_id, "
            + "entity_label, outcome, sensitivity, actor_user_id, actor_name, branch_id, ip_address, correlation_id, "
            + "caused_by, reason, summary, before_json, after_json, metadata_json, hash, prev_hash";

    private final NamedParameterJdbcTemplate jdbc;

    public AuditQueryService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public PageDto<RecordDto> search(Filter f, AuditAccess access, int page, int size) {
        int pageSize = Math.min(Math.max(size, 1), 200);
        int pageNo = Math.max(page, 0);
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = where(f, access, p);
        Long total = jdbc.queryForObject("select count(*) from audit_records " + where, p, Long.class);
        p.addValue("limit", pageSize).addValue("offset", (long) pageNo * pageSize);
        List<RecordDto> rows = jdbc.query("select " + COLUMNS + " from audit_records " + where
                + " order by occurred_at desc, seq desc limit :limit offset :offset", p, mapper(false));
        long count = total == null ? 0 : total;
        return new PageDto<>(rows, pageNo, pageSize, count, (int) Math.ceil(count / (double) pageSize));
    }

    /** Lines for an export: newest first, with their hashes, limited to what the caller may see. */
    @Transactional(readOnly = true)
    public List<RecordDto> export(Filter f, AuditAccess access, int limit) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = where(f, access, p);
        p.addValue("limit", limit);
        return jdbc.query("select " + COLUMNS + " from audit_records " + where
                + " order by occurred_at desc, seq desc limit :limit", p, mapper(true));
    }

    @Transactional(readOnly = true)
    public RecordDto detail(UUID id, AuditAccess access) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", id);
        String where = where(new Filter(null, null, null, null, null, null, null, null, null, null, null, null), access, p);
        List<RecordDto> rows = jdbc.query("select " + COLUMNS + " from audit_records " + where + " and event_id = :id",
                p, mapper(true));
        if (rows.isEmpty()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "error.not_found");
        }
        return rows.get(0);
    }

    /** Lines of the same business operation (same correlation id), caused by or causing this one, or on the same record. */
    @Transactional(readOnly = true)
    public List<RecordDto> related(UUID id, AuditAccess access) {
        RecordDto base = detail(id, access);
        MapSqlParameterSource p = new MapSqlParameterSource("id", id);
        String where = where(new Filter(null, null, null, null, null, null, null, null, null, null, null, null), access, p);
        StringBuilder link = new StringBuilder("(caused_by = :id");
        if (base.causedBy() != null) {
            link.append(" or event_id = :cause");
            p.addValue("cause", base.causedBy());
        }
        if (base.correlationId() != null) {
            link.append(" or correlation_id = :corr");
            p.addValue("corr", base.correlationId());
        }
        if (base.entityType() != null && base.entityId() != null) {
            link.append(" or (entity_type = :etype and entity_id = :eid)");
            p.addValue("etype", base.entityType()).addValue("eid", base.entityId());
        }
        link.append(")");
        return jdbc.query("select " + COLUMNS + " from audit_records " + where + " and event_id <> :id and " + link
                + " order by occurred_at asc, seq asc limit 100", p, mapper(false));
    }

    @Transactional(readOnly = true)
    public MetaDto meta(AuditAccess access) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = where(new Filter(null, null, null, null, null, null, null, null, null, null, null, null), access, p);
        List<String> modules = jdbc.queryForList("select distinct module from audit_records " + where + " order by 1", p, String.class);
        List<String> actions = jdbc.queryForList("select distinct action from audit_records " + where + " order by 1", p, String.class);
        return new MetaDto(modules, actions, List.of("SUCCESS", "FAILURE", "DENIED"), access.levels());
    }

    /** The WHERE clause: the caller's own limits first, then the filters they chose. */
    static String where(Filter f, AuditAccess access, MapSqlParameterSource p) {
        StringBuilder w = new StringBuilder(" where ");
        if (access.levels().isEmpty()) {
            return " where false ";
        }
        w.append("sensitivity in (:levels)");
        p.addValue("levels", access.levels());
        if (access.branchId() != null) {
            w.append(" and branch_id = :myBranch");
            p.addValue("myBranch", access.branchId());
        } else if (f.branchId() != null) {
            w.append(" and branch_id = :branch");
            p.addValue("branch", f.branchId());
        }
        eq(w, p, "module", f.module() == null ? null : f.module().toUpperCase());
        eq(w, p, "action", f.action() == null ? null : f.action().toUpperCase());
        eq(w, p, "entity_type", f.entityType());
        eq(w, p, "entity_id", f.entityId());
        eq(w, p, "actor_user_id", f.actorUserId());
        eq(w, p, "outcome", f.outcome() == null ? null : f.outcome().toUpperCase());
        eq(w, p, "sensitivity", f.sensitivity() == null ? null : f.sensitivity().toUpperCase());
        eq(w, p, "correlation_id", f.correlationId());
        if (f.from() != null) {
            w.append(" and occurred_at >= :from");
            p.addValue("from", Timestamp.from(f.from()));
        }
        if (f.to() != null) {
            w.append(" and occurred_at < :to");
            p.addValue("to", Timestamp.from(f.to()));
        }
        if (f.q() != null && !f.q().isBlank()) {
            w.append(" and (summary ilike :q or entity_label ilike :q or actor_name ilike :q or entity_id ilike :q or reason ilike :q)");
            p.addValue("q", "%" + f.q().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        return w.append(" ").toString();
    }

    private static void eq(StringBuilder w, MapSqlParameterSource p, String column, String value) {
        if (value != null && !value.isBlank()) {
            w.append(" and ").append(column).append(" = :").append(column);
            p.addValue(column, value.trim());
        }
    }

    private static RowMapper<RecordDto> mapper(boolean full) {
        return (rs, i) -> new RecordDto(rs.getLong("seq"), rs.getObject("event_id", UUID.class),
                rs.getTimestamp("occurred_at").toInstant(), rs.getString("service"), rs.getString("module"),
                rs.getString("action"), rs.getString("entity_type"), rs.getString("entity_id"),
                rs.getString("entity_label"), rs.getString("outcome"), rs.getString("sensitivity"),
                rs.getString("actor_user_id"), rs.getString("actor_name"), rs.getObject("branch_id", UUID.class),
                rs.getString("ip_address"), rs.getString("correlation_id"), rs.getObject("caused_by", UUID.class),
                rs.getString("reason"), rs.getString("summary"),
                full ? json(rs.getString("before_json")) : null, full ? json(rs.getString("after_json")) : null,
                full ? json(rs.getString("metadata_json")) : null,
                full ? rs.getString("hash").trim() : null, full ? rs.getString("prev_hash").trim() : null);
    }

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
}
