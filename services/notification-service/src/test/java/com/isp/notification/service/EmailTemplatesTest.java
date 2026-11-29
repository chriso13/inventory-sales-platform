package com.isp.notification.service;

import com.isp.messaging.events.Contracts.LowStockDetected;
import com.isp.messaging.events.Contracts.ReportFileInfo;
import com.isp.messaging.events.Contracts.ReportReady;
import com.isp.messaging.events.Contracts.ReportRecipient;
import com.isp.messaging.events.Contracts.SaleCompleted;
import com.isp.messaging.events.Contracts.SaleCompletedLine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplatesTest {

    private final EmailTemplates templates = TestData.templates();

    private ReportReady report() {
        return new ReportReady(UUID.randomUUID(), "WEEKLY", "2026-03-09", "2026-03-15", "t", "en",
                List.of(new ReportRecipient(null, "Ann", "ann@x.com", "en")),
                List.of(new ReportFileInfo("PDF", "r.pdf", 10)),
                Map.of("orders", "12", "netSales", "$1,234.50", "grossProfit", "$400.00", "margin", "32.4%"));
    }

    @Test
    void reportEmailIsLocalized() {
        var en = templates.report(report(), "Ann", "en");
        assertThat(en.subject()).startsWith("Weekly sales report: ").contains("2026");
        assertThat(en.html()).contains("Hello Ann,").contains("$1,234.50").contains("attached");
        var fr = templates.report(report(), "Ann", "fr");
        assertThat(fr.subject()).startsWith("Rapport de ventes hebdomadaire : ");
        assertThat(fr.html()).contains("Bonjour Ann,").contains("Chiffres clés");
        assertThat(fr.text()).contains("Bonjour Ann,");
    }

    @Test
    void namesAreEscapedInHtmlButNotInText() {
        var c = templates.report(report(), "<b>Ann</b>", "en");
        assertThat(c.html()).contains("&lt;b&gt;Ann&lt;/b&gt;").doesNotContain("<b>Ann</b>");
        assertThat(c.text()).contains("<b>Ann</b>");
    }

    @Test
    void missingNameGivesPlainGreeting() {
        assertThat(templates.report(report(), null, "en").text()).startsWith("Hello,");
    }

    @Test
    void lowStockEmail() {
        var c = templates.lowStock(new LowStockDetected(UUID.randomUUID(), "SKU-1", "Blue Pen", 2, 5), "Bob", "en");
        assertThat(c.subject()).isEqualTo("Low stock: Blue Pen (SKU-1)");
        assertThat(c.html()).contains("Minimum level");
        assertThat(templates.lowStock(new LowStockDetected(UUID.randomUUID(), "SKU-1", "Blue Pen", 2, 5), "Bob", "fr")
                .subject()).isEqualTo("Stock faible : Blue Pen (SKU-1)");
    }

    @Test
    void receiptListsLinesAndTotalsInFrenchFormat() {
        var sale = new SaleCompleted(UUID.randomUUID(), "S-0001", UUID.randomUUID(), new BigDecimal("1200.00"),
                new BigDecimal("0.00"), new BigDecimal("34.50"), new BigDecimal("1234.50"), "cashier",
                Instant.parse("2026-03-10T15:00:00Z"), List.of(new SaleCompletedLine(UUID.randomUUID(), "A", "Chaise",
                2, new BigDecimal("600.00"), new BigDecimal("300.00"))));
        var fr = templates.receipt(sale, "Marie", "fr");
        assertThat(fr.subject()).isEqualTo("Votre reçu S-0001");
        assertThat(fr.html()).contains("Chaise").contains("1 234,50 $").contains("1 200,00 $");
        assertThat(fr.html()).doesNotContain("Remise");   // no discount row when the discount is zero
        var en = templates.receipt(sale, "Mary", "en");
        assertThat(en.html()).contains("$1,234.50");
    }

    @Test
    void refundEmail() {
        var c = templates.refund("S-0001", new BigDecimal("48.60"), "Mary", "en");
        assertThat(c.subject()).isEqualTo("Refund for sale S-0001");
        assertThat(c.text()).contains("$48.60");
    }

    @Test
    void everyEnglishMessageExistsInFrench() {
        var en = java.util.ResourceBundle.getBundle("notification-messages", java.util.Locale.ENGLISH,
                java.util.ResourceBundle.Control.getNoFallbackControl(java.util.ResourceBundle.Control.FORMAT_PROPERTIES));
        var fr = java.util.ResourceBundle.getBundle("notification-messages", java.util.Locale.FRENCH,
                java.util.ResourceBundle.Control.getNoFallbackControl(java.util.ResourceBundle.Control.FORMAT_PROPERTIES));
        assertThat(fr.keySet()).containsAll(en.keySet());
    }
}
