package com.isp.reporting.render;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChartScaleTest {

    @Test
    void roundNumbersStartingAtZero() {
        ChartScale s = ChartScale.of(0, 94.5, 5);
        assertThat(s.min).isEqualTo(0.0);
        assertThat(s.step).isEqualTo(20.0);
        assertThat(s.max).isEqualTo(100.0);
        assertThat(s.ticks()).containsExactly(0.0, 20.0, 40.0, 60.0, 80.0, 100.0);
    }

    @Test
    void negativeValuesExtendBelowZero() {
        ChartScale s = ChartScale.of(-25, 130, 5);
        assertThat(s.min).isLessThanOrEqualTo(-25.0);
        assertThat(s.max).isGreaterThanOrEqualTo(130.0);
        assertThat(s.ticks()).contains(0.0);
    }

    @Test
    void emptyOrAllZeroDataStillGivesAUsableAxis() {
        ChartScale s = ChartScale.of(0, 0, 5);
        assertThat(s.max).isGreaterThan(s.min);
        assertThat(s.ticks().size()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void largeAmounts() {
        ChartScale s = ChartScale.of(0, 123_456.78, 5);
        assertThat(s.max).isGreaterThanOrEqualTo(123_456.78);
        assertThat(s.step).isEqualTo(50_000.0);
    }

    @Test
    void labelsAreShortened() {
        assertThat(PdfCharts.shorten("2026-03-09", 40)).isEqualTo("03-09");
        assertThat(PdfCharts.shorten("A very long product name", 20)).hasSizeLessThanOrEqualTo(6);
    }
}
