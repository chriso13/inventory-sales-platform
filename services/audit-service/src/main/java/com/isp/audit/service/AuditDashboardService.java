package com.isp.audit.service;

import com.isp.audit.service.AuditQueryService.Filter;
import com.isp.audit.web.Dtos.RecordDto;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Numbers for the audit dashboard. Everything is limited to what the caller may see (levels and branch). */
@Service
public class AuditDashboardService {

    public record DayCount(String date, long total, long problems) { }

    public record NameCount(String name, long count) { }

    public record Dashboard(Instant from, Instant to, int days, long total, long failures, long denied, long actors,
                            long openAlerts, List<DayCount> byDay, List<NameCount> byModule,
                            List<NameCount> topActors, List<NameCount> byOutcome, List<RecordDto> recentProblems) { }

    private final NamedParameterJdbcTemplate jdbc;
    private final AuditQueryService query;
    private final AuditAlertService alerts;

    public AuditDashboardService(NamedParameterJdbcTemplate jdbc, AuditQueryService query, AuditAlertService alerts) {
        this.jdbc = jdbc;
        this.query = query;
        this.alerts = alerts;
    }

    @Transactional(readOnly = true)
    public Dashboard build(AuditAccess access, int days) {
        int span = Math.min(Math.max(days, 1), 90);
        Instant to = Instant.now();
        Instant from = LocalDate.now(ZoneOffset.UTC).minusDays(span - 1L).atStartOfDay().toInstant(ZoneOffset.UTC);
        Filter window = new Filter(from, to.plus(1, ChronoUnit.MINUTES), null, null, null, null, null, null, null, null,
                null, null);

        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = AuditQueryService.where(window, access, p);
        Map<String, Object> totals = jdbc.queryForMap("select count(*) as total, "
                + "count(*) filter (where outcome = 'FAILURE') as failures, "
                + "count(*) filter (where outcome = 'DENIED') as denied, "
                + "count(distinct actor_user_id) as actors from audit_records " + where, p);

        Map<String, long[]> perDay = new HashMap<>();
        jdbc.query("select to_char(occurred_at at time zone 'UTC', 'YYYY-MM-DD') as d, count(*) as total, "
                + "count(*) filter (where outcome <> 'SUCCESS') as problems from audit_records " + where
                + " group by 1", p, rs -> {
            perDay.put(rs.getString("d"), new long[]{rs.getLong("total"), rs.getLong("problems")});
        });
        List<DayCount> byDay = new ArrayList<>();
        for (int i = 0; i < span; i++) {
            String d = LocalDate.now(ZoneOffset.UTC).minusDays(span - 1L - i).toString();
            long[] v = perDay.getOrDefault(d, new long[]{0, 0});
            byDay.add(new DayCount(d, v[0], v[1]));
        }

        List<NameCount> byModule = jdbc.query("select module as n, count(*) as c from audit_records " + where
                + " group by module order by c desc, module limit 12", p, (rs, i) -> new NameCount(rs.getString("n"), rs.getLong("c")));
        List<NameCount> topActors = jdbc.query("select coalesce(actor_name, 'System') as n, count(*) as c from audit_records "
                + where + " group by 1 order by c desc, 1 limit 8", p, (rs, i) -> new NameCount(rs.getString("n"), rs.getLong("c")));
        List<NameCount> byOutcome = jdbc.query("select outcome as n, count(*) as c from audit_records " + where
                + " group by outcome order by c desc", p, (rs, i) -> new NameCount(rs.getString("n"), rs.getLong("c")));

        Filter problems = new Filter(from, to.plus(1, ChronoUnit.MINUTES), null, null, null, null, null, null, null, null,
                null, null);
        List<RecordDto> recent = new ArrayList<>();
        for (String outcome : List.of("FAILURE", "DENIED")) {
            recent.addAll(query.search(new Filter(problems.from(), problems.to(), null, null, null, null, null, outcome,
                    null, null, null, null), access, 0, 6).content());
        }
        recent.sort((a, b) -> b.occurredAt().compareTo(a.occurredAt()));
        if (recent.size() > 10) {
            recent = new ArrayList<>(recent.subList(0, 10));
        }
        return new Dashboard(from, to, span, num(totals.get("total")), num(totals.get("failures")),
                num(totals.get("denied")), num(totals.get("actors")), alerts.openCount(access), byDay, byModule,
                topActors, byOutcome, recent);
    }

    private static long num(Object o) {
        return o == null ? 0 : ((Number) o).longValue();
    }
}
