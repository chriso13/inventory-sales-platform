package com.isp.payment.web;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Service-to-service only (X-Internal-Key): reporting-service reads cash-register results of a period, per branch. */
@RestController
@RequestMapping("/internal/registers")
@Hidden
public class InternalRegisterController {

    /** Amounts are in the branch currency. over = counted above expected, short = counted below expected (positive). */
    public record BranchRegisterSummary(UUID branchId, long shifts, BigDecimal over, BigDecimal shortage, long flagged,
                                        long awaitingReview) { }

    private final JdbcTemplate jdbc;

    InternalRegisterController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Shifts that CLOSED in the period (days in the business time zone). */
    @GetMapping("/summary")
    public List<BranchRegisterSummary> summary(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "UTC") String zone) {
        ZoneId z = ZoneId.of(zone);
        Instant start = from.atStartOfDay(z).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(z).toInstant();
        return jdbc.query("select branch_id, count(*), "
                        + "coalesce(sum(case when variance > 0 then variance else 0 end), 0), "
                        + "coalesce(sum(case when variance < 0 then -variance else 0 end), 0), "
                        + "count(*) filter (where review_required), "
                        + "count(*) filter (where review_required and reviewed_at is null) "
                        + "from register_shifts where status = 'CLOSED' and closed_at >= ? and closed_at < ? "
                        + "group by branch_id",
                (rs, i) -> new BranchRegisterSummary(rs.getObject(1, UUID.class), rs.getLong(2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4), rs.getLong(5), rs.getLong(6)),
                java.sql.Timestamp.from(start), java.sql.Timestamp.from(end));
    }
}
