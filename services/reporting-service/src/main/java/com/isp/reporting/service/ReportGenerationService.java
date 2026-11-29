package com.isp.reporting.service;

import com.isp.common.security.BranchScope;
import com.isp.common.web.BusinessException;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.Events;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.ReportFileInfo;
import com.isp.messaging.events.Contracts.ReportReady;
import com.isp.messaging.events.Contracts.ReportRecipient;
import com.isp.reporting.config.ReportingProperties;
import com.isp.reporting.domain.Report;
import com.isp.reporting.domain.ReportHeader;
import com.isp.reporting.domain.ReportOrigin;
import com.isp.reporting.domain.ReportStatus;
import com.isp.reporting.domain.ReportType;
import com.isp.reporting.render.ExcelRenderer;
import com.isp.reporting.render.HeaderInfo;
import com.isp.reporting.render.Labels;
import com.isp.reporting.render.PdfRenderer;
import com.isp.reporting.repo.ReportFileStore;
import com.isp.reporting.repo.ReportRepository;
import com.isp.reporting.service.BranchClient.BranchInfo;
import com.isp.reporting.service.ReportConsolidator.Part;
import com.isp.reporting.service.ReportData.Summary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Creates a report: row (GENERATING) -> figures -> PDF + Excel -> row READY. Scheduled reports are then announced
 * with a ReportReady event (transactional outbox) so notification-service can email them to the recipients.
 */
@Service
public class ReportGenerationService {

    private static final Logger log = LoggerFactory.getLogger(ReportGenerationService.class);
    static final int MAX_CUSTOM_DAYS = 366;

    private final ReportRepository reports;
    private final ReportFileStore files;
    private final ReportDataService data;
    private final InventoryClient inventory;
    private final CreditClient credit;
    private final FinanceClient finance;
    private final BranchClient branches;
    private final RecipientService recipients;
    private final ReportHeaderService headers;
    private final PdfRenderer pdf;
    private final ExcelRenderer excel;
    private final OutboxService outbox;
    private final TransactionTemplate tx;
    private final ReportingProperties props;
    private final Clock clock;

    public ReportGenerationService(ReportRepository reports, ReportFileStore files, ReportDataService data,
                                   InventoryClient inventory, CreditClient credit, FinanceClient finance, BranchClient branches, RecipientService recipients,
                                   ReportHeaderService headers, PdfRenderer pdf, ExcelRenderer excel, OutboxService outbox, TransactionTemplate tx,
                                   ReportingProperties props, Clock clock) {
        this.reports = reports;
        this.files = files;
        this.data = data;
        this.inventory = inventory;
        this.credit = credit;
        this.finance = finance;
        this.branches = branches;
        this.recipients = recipients;
        this.headers = headers;
        this.pdf = pdf;
        this.excel = excel;
        this.outbox = outbox;
        this.tx = tx;
        this.props = props;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ manual
    /** @return the finished (READY) report. Reports are small, so this is done while the request waits. */
    public Report generateManual(ReportType type, LocalDate start, LocalDate end, LocalDate reference,
                                 String language, UUID headerId, String requestedBy, BranchScope scope) {
        LocalDate today = LocalDate.now(clock);
        LocalDate from;
        LocalDate to;
        if (type == ReportType.CUSTOM) {
            if (start == null || end == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.report_dates_required");
            }
            if (start.isAfter(end) || ChronoUnit.DAYS.between(start, end) + 1 > MAX_CUSTOM_DAYS) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "error.report_range_invalid");
            }
            from = start;
            to = end;
        } else {
            var p = reference != null ? ReportPeriods.containing(type, reference) : ReportPeriods.lastCompleted(type, today);
            from = p.start();
            to = p.end();
        }
        ReportHeader header = headers.resolve(headerId);   // 404 when the chosen header does not exist (any more)
        Report r = new Report();
        r.setType(type);
        r.setPeriodStart(from);
        r.setPeriodEnd(to);
        r.setOrigin(ReportOrigin.MANUAL);
        scope(r, scope.filter());
        r.setHeaderId(header == null ? null : header.getId());
        r.setHeaderName(header == null ? null : header.getName());
        r.setLanguage(normalize(language));
        r.setRequestedBy(requestedBy);
        r.setTitle(title(r));
        tx.executeWithoutResult(s -> reports.save(r));
        try {
            build(r, HeaderInfo.from(header));
        } catch (Exception e) {
            markFailed(r, e);
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "error.report_failed");
        }
        return reports.findById(r.getId()).orElseThrow();
    }

    // ------------------------------------------------------------------ scheduled
    /** @return the new report, or empty when that period already has one (also true if another instance won). */
    public Optional<Report> generateScheduled(ReportType type, LocalDate start, LocalDate end) {
        if (reports.existsByTypeAndPeriodStartAndOrigin(type, start, ReportOrigin.SCHEDULED)) {
            return Optional.empty();
        }
        ReportHeader header = headers.resolve(null);       // scheduled reports use the default header, if any
        Report r = new Report();
        r.setType(type);
        r.setPeriodStart(start);
        r.setPeriodEnd(end);
        r.setOrigin(ReportOrigin.SCHEDULED);
        scope(r, null);                                    // scheduled reports cover the whole business
        r.setHeaderId(header == null ? null : header.getId());
        r.setHeaderName(header == null ? null : header.getName());
        r.setLanguage(normalize(props.getDefaultLanguage()));
        r.setRequestedBy("system");
        r.setTitle(title(r));
        try {
            tx.executeWithoutResult(s -> reports.saveAndFlush(r));
        } catch (DataIntegrityViolationException e) {
            return Optional.empty();   // another instance created it first
        }
        try {
            build(r, HeaderInfo.from(header));
        } catch (Exception e) {
            log.error("Scheduled {} report {} - {} failed, it will be retried: {}", type, start, end, e.toString());
            // remove the row: the unique index would otherwise block every later attempt for this period
            tx.executeWithoutResult(s -> reports.deleteById(r.getId()));
            return Optional.empty();
        }
        return Optional.of(reports.findById(r.getId()).orElseThrow());
    }

    /**
     * Publishes ReportReady for a scheduled report that has not been announced yet. If user-service cannot be
     * reached, nothing changes and the scheduler tries again on its next run.
     */
    public boolean announce(UUID reportId) {
        Report r = reports.findById(reportId).orElse(null);
        if (r == null || r.getStatus() != ReportStatus.READY || r.getNotifiedAt() != null
                || r.getOrigin() != ReportOrigin.SCHEDULED) {
            return false;
        }
        List<ReportRecipient> to;
        try {
            to = recipients.resolve(r.getType());
        } catch (BusinessException e) {
            return false;
        }
        List<ReportFileInfo> infos = files.list(reportId).stream()
                .map(f -> new ReportFileInfo(f.format(), f.filename(), f.sizeBytes())).toList();
        Map<String, String> highlights = highlights(r);
        tx.executeWithoutResult(s -> {
            Report fresh = reports.findById(reportId).orElseThrow();
            if (fresh.getNotifiedAt() != null) {
                return;
            }
            if (!to.isEmpty()) {
                outbox.publish(EventTopics.REPORT, reportId.toString(), EventTypes.REPORT_READY,
                        new ReportReady(reportId, r.getType().name(), r.getPeriodStart().toString(),
                                r.getPeriodEnd().toString(), r.getTitle(), r.getLanguage(), to, infos, highlights));
            }
            fresh.setNotifiedAt(Instant.now(clock));   // also set when nobody is subscribed: nothing to retry
        });
        if (to.isEmpty()) {
            log.warn("Report {} is ready but nobody receives reports by email", r.getTitle());
        }
        return true;
    }

    // ------------------------------------------------------------------ the work
    private void build(Report r, HeaderInfo header) {
        ReportData d = figures(r);
        LocalDateTime now = LocalDateTime.now(clock);
        byte[] pdfBytes = pdf.render(d, r.getTitle(), r.getLanguage(), now, header);
        byte[] xlsxBytes = excel.render(d, r.getTitle(), r.getLanguage(), header);
        String base = fileBase(r);
        Summary s = d.summary();
        String summaryJson = Events.toJson(summaryMap(r, s));
        tx.executeWithoutResult(st -> {
            files.save(r.getId(), "PDF", base + ".pdf", pdfBytes);
            files.save(r.getId(), "XLSX", base + ".xlsx", xlsxBytes);
            Report fresh = reports.findById(r.getId()).orElseThrow();
            fresh.setSummary(summaryJson);
            fresh.setStatus(ReportStatus.READY);
            fresh.setGeneratedAt(Instant.now(clock));
        });
        log.info("Report '{}' ready ({} orders)", r.getTitle(), s.orders());
    }

    /**
     * One branch: its own figures in its own currency. Overall: every branch converted to the business currency
     * (rate in force on the last day of the period) and added up, with a by-branch table. Credit is business-wide,
     * so only the overall report has it.
     */
    private ReportData figures(Report r) {
        LocalDate s = r.getPeriodStart();
        LocalDate e = r.getPeriodEnd();
        boolean withStock = shouldIncludeInventory(r);
        if (r.getBranchId() != null) {
            var inv = withStock ? inventory.snapshot(r.getBranchId(), s, e, props.zone()) : null;
            return data.build(s, e, props.zone(), inv, r.getBranchId()).withScope(r.getCurrency(), r.getBranchName(),
                    List.of());
        }
        List<Part> parts = new ArrayList<>();
        Map<UUID, String> names = new LinkedHashMap<>();
        Map<UUID, java.math.BigDecimal> rates = new LinkedHashMap<>();
        for (BranchInfo b : branches.branches()) {
            ReportData d = data.build(s, e, props.zone(), withStock ? inventory.snapshot(b.id(), s, e, props.zone()) : null, b.id());
            boolean idle = d.summary().orders() == 0 && d.summary().returnedRevenue().signum() == 0
                    && d.previous().orders() == 0;
            if (!b.active() && idle) {
                continue;                                  // a closed branch with nothing to show stays out
            }
            var rate = branches.rate(b.currency(), r.getCurrency(), e);
            parts.add(new Part(b.name(), b.currency(), rate, d));
            names.put(b.id(), b.name());
            rates.put(b.id(), rate);
        }
        var money = new ReportData.FinanceData(finance.payables(e), finance.receivables(e),
                ReportConsolidator.registers(finance.registers(s, e, props.zone().getId()), names, rates));
        return ReportConsolidator.consolidate(s, e, r.getCurrency(), parts).withCredit(credit.report(s, e))
                .withFinance(money);
    }

    /** Sets whose figures the report shows (a branch, or null = the whole business) and the currency of its amounts. */
    private void scope(Report r, UUID branchId) {
        if (branchId == null) {
            r.setBranchId(null);
            r.setBranchName(null);
            r.setCurrency(branches.defaultCurrency());
        } else {
            BranchInfo b = branches.branch(branchId);
            r.setBranchId(b.id());
            r.setBranchName(b.name());
            r.setCurrency(b.currency());
        }
    }

    /** Stock is "right now", so it only makes sense for periods that include today or ended recently. */
    private boolean shouldIncludeInventory(Report r) {
        return !r.getPeriodEnd().isBefore(LocalDate.now(clock).minusDays(40));
    }

    private void markFailed(Report r, Exception e) {
        log.error("Report {} failed", r.getId(), e);
        String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        tx.executeWithoutResult(s -> reports.findById(r.getId()).ifPresent(x -> {
            x.setStatus(ReportStatus.FAILED);
            x.setError(msg.length() > 480 ? msg.substring(0, 480) : msg);
        }));
    }

    // ------------------------------------------------------------------ small helpers
    static Map<String, String> summaryMap(Report r, Summary s) {
        Labels l = Labels.of(r.getLanguage()).withCurrency(r.getCurrency());
        Map<String, String> m = new LinkedHashMap<>();
        m.put("orders", l.integer(s.orders()));
        m.put("netSales", l.money(s.netSales()));
        m.put("grossProfit", l.money(s.grossProfit()));
        m.put("margin", l.percent(s.marginPct()));
        m.put("totalCollected", l.money(s.totalCollected()));
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> highlights(Report r) {
        try {
            return r.getSummary() == null ? Map.of() : Events.MAPPER.readValue(r.getSummary(), Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    String title(Report r) {
        Labels l = Labels.of(r.getLanguage());
        String branch = r.getBranchName() == null ? "" : " - " + r.getBranchName();
        return l.get("title." + r.getType().name()) + branch + " - " + l.period(r.getPeriodStart(), r.getPeriodEnd());
    }

    static String fileBase(Report r) {
        String branch = r.getBranchName() == null ? ""
                : "-" + r.getBranchName().toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return "sales-report-" + r.getType().name().toLowerCase() + branch + "-" + r.getPeriodStart() + "_"
                + r.getPeriodEnd();
    }

    private static String normalize(String language) {
        return "fr".equalsIgnoreCase(language) ? "fr" : "en";
    }
}
