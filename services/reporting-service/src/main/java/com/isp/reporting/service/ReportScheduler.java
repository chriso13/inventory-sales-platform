package com.isp.reporting.service;

import com.isp.messaging.audit.AuditEvent;
import com.isp.reporting.audit.Auditor;
import com.isp.reporting.config.ReportingProperties;
import com.isp.reporting.domain.Report;
import com.isp.reporting.domain.ReportOrigin;
import com.isp.reporting.domain.ReportStatus;
import com.isp.reporting.domain.ReportType;
import com.isp.reporting.repo.ReportRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Runs every hour. Each run (1) creates the weekly / monthly / annual report of every period that has ended,
 * if it does not exist yet, and (2) announces finished reports that could not be announced before.
 * Being hourly and idempotent makes it safe after downtime and with several instances.
 */
@Component
public class ReportScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReportScheduler.class);
    static final String INSTALLED_KEY = "installed_on";

    private final ReportGenerationService generation;
    private final ReportRepository reports;
    private final ReportingProperties props;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Auditor auditor;

    public ReportScheduler(ReportGenerationService generation, ReportRepository reports, ReportingProperties props,
                           JdbcTemplate jdbc, Clock clock, Auditor auditor) {
        this.generation = generation;
        this.reports = reports;
        this.props = props;
        this.jdbc = jdbc;
        this.clock = clock;
        this.auditor = auditor;
    }

    @Scheduled(cron = "${reporting.schedule.cron:0 10 * * * *}")
    public void run() {
        if (!props.getSchedule().isEnabled()) {
            return;
        }
        try {
            runOnce();
        } catch (Exception e) {
            log.error("Report scheduler run failed", e);
        }
    }

    /** Public so tests (and nobody else) can drive it. */
    public void runOnce() {
        cleanStale();
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate installed = installedOn(now.toLocalDate());
        for (ReportType type : new ReportType[]{ReportType.WEEKLY, ReportType.MONTHLY, ReportType.ANNUAL}) {
            var period = ReportPeriods.lastCompleted(type, now.toLocalDate());
            boolean afterInstall = !period.end().isBefore(installed);   // no back-filling of history on a new install
            boolean timeReached = !now.isBefore(period.end().plusDays(1).atTime(props.getSchedule().getHour(), 0));
            if (afterInstall && timeReached) {
                try {
                    generation.generateScheduled(type, period.start(), period.end()).ifPresent(r -> {
                        try {
                            auditor.save(auditor.line("REPORT", "GENERATE_SCHEDULED").entity("REPORT", r.getId(), r.getTitle())
                                    .outcome(AuditEvent.SUCCESS).summary("Scheduled " + type + " report created: " + r.getTitle())
                                    .after(Auditor.map("type", type.name(), "from", period.start().toString(),
                                            "to", period.end().toString())));
                        } catch (Exception e) {
                            log.warn("Audit line for scheduled report not written: {}", e.getMessage());
                        }
                    });
                } catch (Exception e) {
                    // e.g. branch-service down or a missing exchange rate: this period is retried on the next run
                    log.warn("Scheduled {} report not created, will retry: {}", type, e.getMessage());
                }
            }
        }
        retryAnnouncements();
    }

    void cleanStale() {
        reports.deleteStaleScheduled(Instant.now(clock).minus(30, ChronoUnit.MINUTES));
    }

    private void retryAnnouncements() {
        Instant after = Instant.now(clock).minus(props.getSchedule().getRetryDays(), ChronoUnit.DAYS);
        for (Report r : reports.findByOriginAndStatusAndNotifiedAtIsNullAndCreatedAtAfter(
                ReportOrigin.SCHEDULED, ReportStatus.READY, after)) {
            generation.announce(r.getId());
        }
    }

    /** The first day this service ever ran; periods that ended before it are never generated automatically. */
    private LocalDate installedOn(LocalDate today) {
        jdbc.update("insert into app_state (key, value) values (?, ?) on conflict (key) do nothing", INSTALLED_KEY,
                today.toString());
        String value = jdbc.queryForObject("select value from app_state where key = ?", String.class, INSTALLED_KEY);
        return LocalDate.parse(value);
    }
}
