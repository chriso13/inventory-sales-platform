package com.isp.reporting.render;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class LabelsTest {

    @Test
    void moneyFormatsPerLanguageWithPlainSpaces() {
        assertThat(Labels.of("en").money(new BigDecimal("1234567.5"))).isEqualTo("$1,234,567.50");
        assertThat(Labels.of("fr").money(new BigDecimal("1234567.5"))).isEqualTo("1 234 567,50 $");
        assertThat(Labels.of("en").money(new BigDecimal("-5"))).isEqualTo("-$5.00");
    }

    @Test
    void otherCurrenciesShowTheirCode() {
        assertThat(Labels.of("en").withCurrency("HTG").money(new BigDecimal("1234.5"))).isEqualTo("HTG 1,234.50");
        assertThat(Labels.of("fr").withCurrency("htg").money(new BigDecimal("1234.5"))).isEqualTo("1 234,50 HTG");
        assertThat(Labels.of("en").withCurrency("USD").money(new BigDecimal("5"))).isEqualTo("$5.00");
        assertThat(Labels.of("en").withCurrency(null).money(new BigDecimal("5"))).isEqualTo("$5.00");
    }

    @Test
    void changeIsRelativeToThePreviousPeriod() {
        Labels en = Labels.of("en");
        assertThat(en.changeText(new BigDecimal("150"), new BigDecimal("100"))).isEqualTo("+50.0%");
        assertThat(en.changeText(new BigDecimal("50"), new BigDecimal("100"))).isEqualTo("-50.0%");
        assertThat(en.changeText(new BigDecimal("50"), BigDecimal.ZERO)).isEqualTo("-");
    }

    @Test
    void everyEnglishKeyExistsInFrench() {
        var en = java.util.ResourceBundle.getBundle("report-labels", java.util.Locale.ENGLISH, java.util.ResourceBundle.Control.getNoFallbackControl(java.util.ResourceBundle.Control.FORMAT_PROPERTIES));
        var fr = java.util.ResourceBundle.getBundle("report-labels", java.util.Locale.FRENCH, java.util.ResourceBundle.Control.getNoFallbackControl(java.util.ResourceBundle.Control.FORMAT_PROPERTIES));
        assertThat(fr.keySet()).containsAll(en.keySet());
    }
}
