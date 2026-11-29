package com.isp.reporting.service;

import com.isp.reporting.domain.ReportType;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

/** Calendar periods: week = Monday to Sunday, month = calendar month, year = calendar year. */
public final class ReportPeriods {
    private ReportPeriods() { }

    public record Period(LocalDate start, LocalDate end) { }

    /** The period that contains the given day. */
    public static Period containing(ReportType type, LocalDate day) {
        return switch (type) {
            case WEEKLY -> new Period(day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
                    day.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)));
            case MONTHLY -> new Period(day.withDayOfMonth(1), day.with(TemporalAdjusters.lastDayOfMonth()));
            case ANNUAL -> new Period(day.withDayOfYear(1), day.with(TemporalAdjusters.lastDayOfYear()));
            case CUSTOM -> throw new IllegalArgumentException("CUSTOM has no calendar period");
        };
    }

    /** The last period that is completely over on the given day. */
    public static Period lastCompleted(ReportType type, LocalDate today) {
        Period current = containing(type, today);
        return containing(type, current.start().minusDays(1));
    }
}
