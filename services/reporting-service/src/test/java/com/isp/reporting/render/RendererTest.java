package com.isp.reporting.render;

import com.isp.reporting.service.ReportData;
import com.isp.reporting.service.ReportData.CreditData;
import com.isp.reporting.service.ReportData.CreditOverdueRow;
import com.isp.reporting.service.ReportData.CreditPaymentRow;
import com.isp.reporting.service.ReportData.CreditUtilizationRow;
import com.isp.reporting.service.ReportData.InventorySummary;
import com.isp.reporting.service.ReportData.LowStockRow;
import com.isp.reporting.service.ReportData.PaymentRow;
import com.isp.reporting.service.ReportData.ProductRow;
import com.isp.reporting.service.ReportData.Summary;
import com.isp.reporting.service.ReportData.TrendRow;
import com.lowagie.text.pdf.PdfReader;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RendererTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static Summary summary(long orders, String net) {
        return new Summary(orders, d("100.00"), d("10.00"), d("0.00"), d(net), d("7.20"), d("97.20"), d("0.00"),
                d("40.00"), d("50.00"), d("55.6"), d("97.20"));
    }

    private static ReportData data(boolean withInventory) {
        var inv = withInventory ? new InventorySummary(10, 120, d("1500.00"), 1,
                List.of(new LowStockRow("A-1", "Widget é", 2, 5))) : null;
        return new ReportData(LocalDate.of(2026, 3, 9), LocalDate.of(2026, 3, 15), summary(3, "90.00"), summary(2, "60.00"),
                false, List.of(new TrendRow("2026-03-09", 3, d("100.00"), d("10.00"), d("0.00"), d("90.00"), d("40.00"),
                d("50.00"))),
                List.of(new ProductRow("A-1", "Widget é", 4, d("100.00"), d("40.00"), d("60.00"))),
                List.of(new PaymentRow("CASH", 2, d("50.00")), new PaymentRow("CHECK", 0, d("0.00")),
                        new PaymentRow("CREDIT_CARD", 1, d("47.20")), new PaymentRow("DEBIT_CARD", 0, d("0.00"))), inv);
    }

    @Test
    void pdfIsAValidDocumentInBothLanguages() throws Exception {
        for (String lang : new String[]{"en", "fr"}) {
            byte[] pdf = new PdfRenderer().render(data(true), "Test report", lang, LocalDateTime.of(2026, 3, 16, 6, 0));
            assertThat(new String(pdf, 0, 4)).isEqualTo("%PDF");
            PdfReader reader = new PdfReader(pdf);
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(1);
            reader.close();
        }
    }

    private static ReportData withFinance() {
        var f = new ReportData.FinanceData(
                List.of(new ReportData.PayableRow("EUR", d("10.00"), d("0.00"), d("5.00"), d("0.00"), d("0.00"), d("15.00"), 2)),
                new ReportData.ReceivableRow(d("1.00"), d("2.00"), d("0.00"), d("0.00"), d("0.00"), d("3.00"), 2),
                List.of(new ReportData.RegisterRow("Main", 4, d("2.00"), d("7.00"), 1, 1)));
        return data(false).withFinance(f);
    }

    @Test
    void financeSectionIsInBothFormatsAndAbsentWithoutIt() throws Exception {
        byte[] pdf = new PdfRenderer().render(withFinance(), "Finance", "fr", LocalDateTime.of(2026, 3, 16, 6, 0));
        assertThat(new String(pdf, 0, 4)).isEqualTo("%PDF");
        byte[] xlsx = new ExcelRenderer().render(withFinance(), "Finance", "en");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            var sh = wb.getSheet("Finance");
            assertThat(sh).isNotNull();
            assertThat(sh.getRow(2).getCell(0).getStringCellValue()).isEqualTo("EUR");
            assertThat(sh.getRow(2).getCell(6).getNumericCellValue()).isEqualTo(15.0);
        }
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(new ExcelRenderer().render(data(false), "No", "en")))) {
            assertThat(wb.getSheet("Finance")).isNull();
        }
    }

    @Test
    void pdfWorksWithoutInventoryData() {
        byte[] pdf = new PdfRenderer().render(data(false), "No inventory", "en", LocalDateTime.of(2026, 3, 16, 6, 0));
        assertThat(pdf.length).isGreaterThan(500);
    }

    @Test
    void excelHoldsRealNumbers() throws Exception {
        byte[] xlsx = new ExcelRenderer().render(data(true), "Test report", "en");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(6);
            var summary = wb.getSheet("Summary");
            assertThat(summary.getRow(4).getCell(0).getStringCellValue()).isEqualTo("Orders");
            assertThat(summary.getRow(4).getCell(1).getNumericCellValue()).isEqualTo(3.0);
            assertThat(wb.getSheet("Products").getRow(1).getCell(3).getNumericCellValue()).isEqualTo(100.0);
            assertThat(wb.getSheet("Payments").getRow(1).getCell(0).getStringCellValue()).isEqualTo("Cash");
        }
    }

    @Test
    void excelFrenchSheetNames() throws Exception {
        byte[] xlsx = new ExcelRenderer().render(data(false), "Rapport", "fr");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            assertThat(wb.getSheet("Résumé")).isNotNull();
            assertThat(wb.getSheet("Inventaire").getRow(0).getCell(0).getStringCellValue()).contains("inventaire");
        }
    }

    private static HeaderInfo header() {
        return new HeaderInfo("Island Market LLC", "Fresh every day", "12 Harbor Rd, Miami FL", "305-555-0101 - shop@example.com",
                "Thank you for your business", HeaderInfo.parse("#2E7D32"));
    }

    @Test
    void pdfWithHeaderAndChartsIsValid() throws Exception {
        for (String lang : new String[]{"en", "fr"}) {
            byte[] withHeader = new PdfRenderer().render(data(true), "Test report", lang,
                    LocalDateTime.of(2026, 3, 16, 6, 0), header());
            byte[] without = new PdfRenderer().render(data(true), "Test report", lang, LocalDateTime.of(2026, 3, 16, 6, 0));
            assertThat(new String(withHeader, 0, 4)).isEqualTo("%PDF");
            assertThat(withHeader.length).isGreaterThan(without.length);   // the header band and footer add content
            PdfReader reader = new PdfReader(withHeader);
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(1);
            reader.close();
        }
    }

    @Test
    void pdfChartsHandleManyColumnsAndNegativeValues() throws Exception {
        var rows = new java.util.ArrayList<TrendRow>();
        for (int i = 1; i <= 60; i++) {
            BigDecimal net = i % 7 == 0 ? d("-25.00") : d(String.valueOf(10 + i * 3));
            rows.add(new TrendRow("2026-03-" + String.format("%02d", (i % 28) + 1), i, d("100.00"), d("0.00"), d("0.00"),
                    net, d("40.00"), d("50.00")));
        }
        var base = data(false);
        var many = new ReportData(base.start(), base.end(), base.summary(), base.previous(), false, rows,
                base.topProducts(), base.payments(), null);
        byte[] pdf = new PdfRenderer().render(many, "Many", "en", LocalDateTime.of(2026, 3, 16, 6, 0), header());
        assertThat(new String(pdf, 0, 4)).isEqualTo("%PDF");
    }

    @Test
    void excelHasNativeChartsAndTheHeaderBlock() throws Exception {
        byte[] xlsx = new ExcelRenderer().render(data(true), "Test report", "en", header());
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            var summary = wb.getSheet("Summary");
            assertThat(summary.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Island Market LLC");
            // the table moved down: find the "Orders" row below the header block
            boolean found = false;
            for (int r = 1; r < 20; r++) {
                var row = summary.getRow(r);
                if (row != null && row.getCell(0) != null && "Orders".equals(row.getCell(0).getStringCellValue())) {
                    assertThat(row.getCell(1).getNumericCellValue()).isEqualTo(3.0);
                    found = true;
                }
            }
            assertThat(found).isTrue();
            for (String sheet : new String[]{"Trend", "Products", "Payments"}) {
                assertThat(wb.getSheet(sheet).getDrawingPatriarch().getCharts()).hasSize(1);
            }
        }
    }

    @Test
    void headerColourParsingFallsBackToTheDefault() {
        assertThat(HeaderInfo.parse("#2E7D32")).isEqualTo(new java.awt.Color(0x2E, 0x7D, 0x32));
        assertThat(HeaderInfo.parse("green")).isEqualTo(HeaderInfo.DEFAULT_ACCENT);
        assertThat(HeaderInfo.parse(null)).isEqualTo(HeaderInfo.DEFAULT_ACCENT);
    }

    @Test
    void creditSectionIsRenderedInBothFormatsAndSurvivesMissingData() throws Exception {
        var credit = new CreditData(LocalDate.of(2026, 3, 9), LocalDate.of(2026, 3, 15), 2, d("500.00"), 3,
                d("130.00"), 2, d("90.00"), d("40.00"), d("460.00"),
                List.of(new CreditOverdueRow("Ana Pérez", "CR-000001", d("40.00"), LocalDate.of(2026, 3, 1), 14)),
                List.of(new CreditUtilizationRow("Ana Pérez", "CR-000001", d("200.00"), d("40.00"), d("20.00"))),
                List.of(new CreditPaymentRow(LocalDate.of(2026, 3, 12), "CPAY-1", "Ana Pérez", "CASH", d("90.00"),
                        d("40.00"))));
        var withCredit = data(true).withCredit(credit);
        for (String lang : new String[]{"en", "fr"}) {
            byte[] pdf = new PdfRenderer().render(withCredit, "Credit", lang, LocalDateTime.of(2026, 3, 16, 6, 0), header());
            assertThat(new String(pdf, 0, 4)).isEqualTo("%PDF");
            byte[] none = new PdfRenderer().render(data(true), "Credit", lang, LocalDateTime.of(2026, 3, 16, 6, 0), header());
            assertThat(new String(none, 0, 4)).isEqualTo("%PDF");
        }
        byte[] xlsx = new ExcelRenderer().render(withCredit, "Credit", "en", header());
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            var sh = wb.getSheet("Credit");
            assertThat(sh).isNotNull();
            assertThat(sh.getRow(4).getCell(1).getNumericCellValue()).isEqualTo(40.0);
        }
    }
}
