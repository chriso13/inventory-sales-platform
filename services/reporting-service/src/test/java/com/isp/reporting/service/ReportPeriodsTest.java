package com.isp.reporting.service;

import com.isp.reporting.domain.ReportType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportPeriodsTest {

    @Test
    void weekRunsMondayToSunday() {
        var p = ReportPeriods.containing(ReportType.WEEKLY, LocalDate.of(2026, 3, 11));   // a Wednesday
        assertThat(p.start()).isEqualTo(LocalDate.of(2026, 3, 9));
        assertThat(p.end()).isEqualTo(LocalDate.of(2026, 3, 15));
    }

    @Test
    void lastCompletedWeekOnAMondayIsTheWeekThatJustEnded() {
        var p = ReportPeriods.lastCompleted(ReportType.WEEKLY, LocalDate.of(2026, 3, 9));
        assertThat(p.start()).isEqualTo(LocalDate.of(2026, 3, 2));
        assertThat(p.end()).isEqualTo(LocalDate.of(2026, 3, 8));
    }

    @Test
    void lastCompletedMonthHandlesYearBoundaryAndLeapYear() {
        var jan = ReportPeriods.lastCompleted(ReportType.MONTHLY, LocalDate.of(2026, 1, 1));
        assertThat(jan.start()).isEqualTo(LocalDate.of(2025, 12, 1));
        assertThat(jan.end()).isEqualTo(LocalDate.of(2025, 12, 31));
        var mar = ReportPeriods.lastCompleted(ReportType.MONTHLY, LocalDate.of(2028, 3, 15));
        assertThat(mar.end()).isEqualTo(LocalDate.of(2028, 2, 29));
    }

    @Test
    void lastCompletedYear() {
        var p = ReportPeriods.lastCompleted(ReportType.ANNUAL, LocalDate.of(2026, 1, 1));
        assertThat(p.start()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(p.end()).isEqualTo(LocalDate.of(2025, 12, 31));
    }

    @Test
    void customHasNoCalendarPeriod() {
        assertThatThrownBy(() -> ReportPeriods.containing(ReportType.CUSTOM, LocalDate.now()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void trendKeysIncludeEmptyDays() {
        assertThat(ReportDataService.keys(LocalDate.of(2026, 2, 27), LocalDate.of(2026, 3, 2), false))
                .containsExactly("2026-02-27", "2026-02-28", "2026-03-01", "2026-03-02");
        assertThat(ReportDataService.keys(LocalDate.of(2025, 11, 1), LocalDate.of(2026, 1, 31), true))
                .containsExactly("2025-11", "2025-12", "2026-01");
    }
}
