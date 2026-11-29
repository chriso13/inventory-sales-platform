package com.isp.reporting.render;

import com.isp.reporting.service.ReportData;
import com.isp.reporting.service.ReportData.Summary;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xddf.usermodel.chart.AxisCrosses;
import org.apache.poi.xddf.usermodel.chart.AxisPosition;
import org.apache.poi.xddf.usermodel.chart.BarDirection;
import org.apache.poi.xddf.usermodel.chart.ChartTypes;
import org.apache.poi.xddf.usermodel.chart.XDDFBarChartData;
import org.apache.poi.xddf.usermodel.chart.XDDFCategoryAxis;
import org.apache.poi.xddf.usermodel.chart.XDDFDataSource;
import org.apache.poi.xddf.usermodel.chart.XDDFDataSourcesFactory;
import org.apache.poi.xddf.usermodel.chart.XDDFNumericalDataSource;
import org.apache.poi.xddf.usermodel.chart.XDDFValueAxis;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFChart;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFDrawing;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;

/** The same figures as the PDF, as real numbers (not text), so the accountant can sort and calculate. */
@Component
public class ExcelRenderer {

    public byte[] render(ReportData d, String title, String language) {
        return render(d, title, language, null);
    }

    /** @param header the company block written at the top of the Summary sheet; null = none */
    public byte[] render(ReportData d, String title, String language, HeaderInfo header) {
        Labels l = Labels.of(language).withCurrency(d.currency());
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Styles s = new Styles(wb, header != null ? header.accent() : null, d.currency());
            summarySheet(wb, s, d, l, title, header);
            branchesSheet(wb, s, d, l);
            trendSheet(wb, s, d, l);
            productsSheet(wb, s, d, l);
            paymentsSheet(wb, s, d, l);
            creditSheet(wb, s, d, l);
            financeSheet(wb, s, d, l);
            inventorySheet(wb, s, d, l);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Excel file could not be built", e);
        }
    }

    // ------------------------------------------------------------------ sheets
    private void summarySheet(XSSFWorkbook wb, Styles s, ReportData d, Labels l, String title, HeaderInfo header) {
        Sheet sh = wb.createSheet(l.get("sheet.summary"));
        int top = headerBlock(sh, s, header);
        sh.createRow(top).createCell(0).setCellValue(title);
        sh.getRow(top).getCell(0).setCellStyle(s.title);
        sh.createRow(top + 1).createCell(0).setCellValue(l.get("period") + ": " + l.period(d.start(), d.end()));
        sh.getRow(top + 1).createCell(1).setCellValue(d.scopeName() != null ? l.get("branch") + ": " + d.scopeName()
                : l.get("scope.all") + " - " + l.get("currency") + " " + d.currency());

        Row h = sh.createRow(top + 3);
        head(h, s, "", l.get("current"), l.get("previous"), l.get("change"));
        Summary c = d.summary();
        Summary p = d.previous();
        int r = top + 4;
        r = line(sh, s, r, l.get("orders"), c.orders(), p.orders(), false);
        r = line(sh, s, r, l.get("gross"), c.grossSales(), p.grossSales(), true);
        r = line(sh, s, r, l.get("discounts"), c.discounts(), p.discounts(), true);
        r = line(sh, s, r, l.get("returns"), c.returnedRevenue(), p.returnedRevenue(), true);
        r = line(sh, s, r, l.get("net"), c.netSales(), p.netSales(), true);
        r = line(sh, s, r, l.get("cogs"), c.cogs(), p.cogs(), true);
        r = line(sh, s, r, l.get("profit"), c.grossProfit(), p.grossProfit(), true);
        Row m = sh.createRow(r++);
        m.createCell(0).setCellValue(l.get("margin"));
        num(m, 1, c.marginPct().doubleValue() / 100, s.percent);
        num(m, 2, p.marginPct().doubleValue() / 100, s.percent);
        r = line(sh, s, r, l.get("tax"), c.tax(), p.tax(), true);
        r = line(sh, s, r, l.get("collected"), c.totalCollected(), p.totalCollected(), true);
        r = line(sh, s, r, l.get("refunds"), c.refunds(), p.refunds(), true);
        line(sh, s, r, l.get("average"), c.averageOrder(), p.averageOrder(), true);
        sh.setColumnWidth(0, 12000);
        for (int i = 1; i <= 3; i++) {
            sh.setColumnWidth(i, 5000);
        }
    }

    /** Company block at the top of the Summary sheet. @return the first free row (0 when there is no header). */
    private int headerBlock(Sheet sh, Styles s, HeaderInfo h) {
        if (h == null) {
            return 0;
        }
        int r = 0;
        sh.createRow(r).createCell(0).setCellValue(h.companyName());
        sh.getRow(r++).getCell(0).setCellStyle(s.company);
        for (String line : new String[]{h.tagline(), h.address(), h.contact(), h.footerText()}) {
            if (line != null && !line.isBlank()) {
                sh.createRow(r++).createCell(0).setCellValue(line);
            }
        }
        return r + 1;
    }

    /**
     * A column chart of one number column, placed to the right of the table. The chart is a real Excel chart, so it
     * can be restyled in Excel. Nothing is drawn when there are no rows.
     */
    private void columnChart(Sheet sheet, String title, int labelCol, int valueCol, int firstRow, int lastRow,
                             int anchorCol, String seriesName) {
        if (lastRow < firstRow) {
            return;
        }
        XSSFSheet sh = (XSSFSheet) sheet;
        XSSFDrawing drawing = sh.createDrawingPatriarch();
        XSSFClientAnchor anchor = drawing.createAnchor(0, 0, 0, 0, anchorCol, 1, anchorCol + 9, 21);
        XSSFChart chart = drawing.createChart(anchor);
        chart.setTitleText(title);
        chart.setTitleOverlay(false);
        XDDFCategoryAxis bottom = chart.createCategoryAxis(AxisPosition.BOTTOM);
        XDDFValueAxis left = chart.createValueAxis(AxisPosition.LEFT);
        left.setCrosses(AxisCrosses.AUTO_ZERO);
        XDDFDataSource<String> categories = XDDFDataSourcesFactory.fromStringCellRange(sh,
                new CellRangeAddress(firstRow, lastRow, labelCol, labelCol));
        XDDFNumericalDataSource<Double> values = XDDFDataSourcesFactory.fromNumericCellRange(sh,
                new CellRangeAddress(firstRow, lastRow, valueCol, valueCol));
        XDDFBarChartData data = (XDDFBarChartData) chart.createData(ChartTypes.BAR, bottom, left);
        data.setBarDirection(BarDirection.COL);
        XDDFBarChartData.Series series = (XDDFBarChartData.Series) data.addSeries(categories, values);
        series.setTitle(seriesName, new CellReference(sh.getSheetName(), 0, valueCol, true, true));
        chart.plot(data);
        colourEachColumn(chart, lastRow - firstRow + 1);
    }

    /** Gives every column of the chart its own colour (same palette as the PDF). */
    private static void colourEachColumn(XSSFChart chart, int columns) {
        org.openxmlformats.schemas.drawingml.x2006.chart.CTBarSer ser =
                chart.getCTChart().getPlotArea().getBarChartArray(0).getSerArray(0);
        for (int i = 0; i < columns; i++) {
            java.awt.Color c = PdfCharts.colour(i);
            org.openxmlformats.schemas.drawingml.x2006.chart.CTDPt point = ser.addNewDPt();
            point.addNewIdx().setVal(i);
            point.addNewInvertIfNegative().setVal(false);
            point.addNewSpPr().addNewSolidFill().addNewSrgbClr().setVal(new byte[]{(byte) c.getRed(), (byte) c.getGreen(), (byte) c.getBlue()});
        }
    }

    private int line(Sheet sh, Styles s, int r, String label, Number now, Number before, boolean money) {
        Row row = sh.createRow(r);
        row.createCell(0).setCellValue(label);
        CellStyle st = money ? s.money : s.integer;
        num(row, 1, now.doubleValue(), st);
        num(row, 2, before.doubleValue(), st);
        BigDecimal ch = Labels.change(BigDecimal.valueOf(now.doubleValue()), BigDecimal.valueOf(before.doubleValue()));
        if (ch != null) {
            num(row, 3, ch.doubleValue() / 100, s.percent);
        }
        return r + 1;
    }

    /** Overall report only: every branch, converted to the report currency. */
    private void branchesSheet(XSSFWorkbook wb, Styles s, ReportData d, Labels l) {
        if (d.branches().isEmpty()) {
            return;
        }
        Sheet sh = wb.createSheet(l.get("sheet.branches"));
        head(sh.createRow(0), s, l.get("branch"), l.get("currency"), l.get("rate"), l.get("orders"), l.get("net"),
                l.get("profit"), l.get("collected"));
        int r = 1;
        for (var b : d.branches()) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(b.name());
            row.createCell(1).setCellValue(b.currency());
            num(row, 2, b.rate().doubleValue(), s.rate);
            num(row, 3, b.orders(), s.integer);
            num(row, 4, b.netSales().doubleValue(), s.money);
            num(row, 5, b.grossProfit().doubleValue(), s.money);
            num(row, 6, b.totalCollected().doubleValue(), s.money);
        }
        sh.createRow(r + 1).createCell(0).setCellValue(l.get("branches.note") + " " + d.currency());
        sh.createFreezePane(0, 1);
        sh.setColumnWidth(0, 9000);
        for (int i = 1; i < 7; i++) {
            sh.setColumnWidth(i, 4800);
        }
        columnChart(sh, l.get("sheet.branches"), 0, 4, 1, r - 1, 8, l.get("net"));
    }

    private void trendSheet(XSSFWorkbook wb, Styles s, ReportData d, Labels l) {
        Sheet sh = wb.createSheet(l.get("sheet.trend"));
        head(sh.createRow(0), s, l.get(d.trendByMonth() ? "month" : "date"), l.get("orders"), l.get("gross"),
                l.get("discounts"), l.get("returns"), l.get("net"), l.get("cogs"), l.get("profit"));
        int r = 1;
        for (var t : d.trend()) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(t.label());
            num(row, 1, t.orders(), s.integer);
            num(row, 2, t.gross().doubleValue(), s.money);
            num(row, 3, t.discounts().doubleValue(), s.money);
            num(row, 4, t.returns().doubleValue(), s.money);
            num(row, 5, t.net().doubleValue(), s.money);
            num(row, 6, t.cogs().doubleValue(), s.money);
            num(row, 7, t.profit().doubleValue(), s.money);
        }
        sh.createFreezePane(0, 1);
        widths(sh, 8);
        columnChart(sh, l.get(d.trendByMonth() ? "trend.month" : "trend.day"), 0, 5, 1, r - 1, 9, l.get("net"));
    }

    private void productsSheet(XSSFWorkbook wb, Styles s, ReportData d, Labels l) {
        Sheet sh = wb.createSheet(l.get("sheet.products"));
        head(sh.createRow(0), s, l.get("sku"), l.get("product"), l.get("units"), l.get("revenue"), l.get("cost"),
                l.get("profit"));
        int r = 1;
        for (var p : d.topProducts()) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(p.sku());
            row.createCell(1).setCellValue(p.name());
            num(row, 2, p.units(), s.integer);
            num(row, 3, p.revenue().doubleValue(), s.money);
            num(row, 4, p.cost().doubleValue(), s.money);
            num(row, 5, p.profit().doubleValue(), s.money);
        }
        sh.createFreezePane(0, 1);
        widths(sh, 6);
        sh.setColumnWidth(1, 9000);
        columnChart(sh, l.get("products"), 0, 3, 1, Math.min(r - 1, 8), 7, l.get("revenue"));
    }

    private void paymentsSheet(XSSFWorkbook wb, Styles s, ReportData d, Labels l) {
        Sheet sh = wb.createSheet(l.get("sheet.payments"));
        head(sh.createRow(0), s, l.get("method"), l.get("count"), l.get("amount"));
        int r = 1;
        for (var p : d.payments()) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(l.get("method." + p.method()));
            num(row, 1, p.count(), s.integer);
            num(row, 2, p.amount().doubleValue(), s.money);
        }
        widths(sh, 3);
        columnChart(sh, l.get("payments"), 0, 2, 1, r - 1, 4, l.get("amount"));
    }

    private void creditSheet(XSSFWorkbook wb, Styles s, ReportData d, Labels l) {
        Sheet sh = wb.createSheet(l.get("sheet.credit"));
        var c = d.credit();
        if (c == null) {
            sh.createRow(0).createCell(0).setCellValue(l.get("credit.unavailable"));
            return;
        }
        int r = 0;
        r = kv(sh, s, r, l.get("credit.accounts"), c.accounts(), s.integer);
        r = kv(sh, s, r, l.get("credit.extended"), c.totalCreditExtended().doubleValue(), s.money);
        r = kv(sh, s, r, l.get("credit.purchases"), c.creditPurchases().doubleValue(), s.money);
        r = kv(sh, s, r, l.get("credit.repayments"), c.repayments().doubleValue(), s.money);
        r = kv(sh, s, r, l.get("credit.outstanding"), c.outstandingAtEnd().doubleValue(), s.money);
        r = kv(sh, s, r, l.get("credit.available"), c.availableAtEnd().doubleValue(), s.money);
        r += 1;
        head(sh.createRow(r++), s, l.get("credit.customer"), l.get("credit.account"), l.get("credit.limit"),
                l.get("credit.owed"), l.get("credit.percent"));
        for (var u : c.utilization()) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(u.customerName());
            row.createCell(1).setCellValue(u.accountNumber());
            num(row, 2, u.creditLimit().doubleValue(), s.money);
            num(row, 3, u.outstanding().doubleValue(), s.money);
            num(row, 4, u.utilizationPercent().doubleValue(), s.money);
        }
        r += 1;
        head(sh.createRow(r++), s, l.get("credit.overdue"), l.get("credit.account"), l.get("amount"),
                l.get("credit.oldest"), l.get("credit.days"));
        for (var o : c.overdue()) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(o.customerName());
            row.createCell(1).setCellValue(o.accountNumber());
            num(row, 2, o.overdueAmount().doubleValue(), s.money);
            row.createCell(3).setCellValue(l.date(o.oldestDueDate()));
            num(row, 4, o.daysOverdue(), s.integer);
        }
        r += 1;
        head(sh.createRow(r++), s, l.get("date"), l.get("credit.reference"), l.get("credit.customer"),
                l.get("method"), l.get("amount"), l.get("credit.remaining"));
        for (var p : c.payments()) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(l.date(p.date()));
            row.createCell(1).setCellValue(p.reference());
            row.createCell(2).setCellValue(p.customerName());
            row.createCell(3).setCellValue(l.get("method." + p.method()));
            num(row, 4, p.amount().doubleValue(), s.money);
            num(row, 5, p.remainingAfter().doubleValue(), s.money);
        }
        r += 1;
        sh.createRow(r).createCell(0).setCellValue(l.get("credit.note"));
        widths(sh, 6);
        sh.setColumnWidth(0, 9000);
        sh.setColumnWidth(2, 7000);
    }

    private void financeSheet(XSSFWorkbook wb, Styles s, ReportData d, Labels l) {
        var f = d.finance();
        if (f == null) {
            return;
        }
        Sheet sh = wb.createSheet(l.get("sheet.finance"));
        int r = 0;
        if (f.payables() == null || f.receivables() == null || f.registers() == null) {
            sh.createRow(r++).createCell(0).setCellValue(l.get("finance.unavailable"));
        }
        sh.createRow(r++).createCell(0).setCellValue(l.get("finance.payables"));
        if (f.payables() != null) {
            head(sh.createRow(r++), s, l.get("finance.currency"), l.get("finance.notdue"), l.get("finance.d30"),
                    l.get("finance.d60"), l.get("finance.d90"), l.get("finance.o90"), l.get("finance.total"),
                    l.get("finance.bills"));
            for (var p : f.payables()) {
                Row row = sh.createRow(r++);
                row.createCell(0).setCellValue(p.currency());
                num(row, 1, p.notDue().doubleValue(), s.money);
                num(row, 2, p.days1to30().doubleValue(), s.money);
                num(row, 3, p.days31to60().doubleValue(), s.money);
                num(row, 4, p.days61to90().doubleValue(), s.money);
                num(row, 5, p.over90().doubleValue(), s.money);
                num(row, 6, p.total().doubleValue(), s.money);
                num(row, 7, p.bills(), s.integer);
            }
        }
        r += 1;
        sh.createRow(r++).createCell(0).setCellValue(l.get("finance.receivables"));
        if (f.receivables() != null) {
            var c = f.receivables();
            head(sh.createRow(r++), s, l.get("finance.notdue"), l.get("finance.d30"), l.get("finance.d60"),
                    l.get("finance.d90"), l.get("finance.o90"), l.get("finance.total"), l.get("finance.purchases"));
            Row row = sh.createRow(r++);
            num(row, 0, c.notDue().doubleValue(), s.money);
            num(row, 1, c.days1to30().doubleValue(), s.money);
            num(row, 2, c.days31to60().doubleValue(), s.money);
            num(row, 3, c.days61to90().doubleValue(), s.money);
            num(row, 4, c.over90().doubleValue(), s.money);
            num(row, 5, c.total().doubleValue(), s.money);
            num(row, 6, c.purchases(), s.integer);
        }
        r += 1;
        sh.createRow(r++).createCell(0).setCellValue(l.get("finance.registers"));
        if (f.registers() != null) {
            head(sh.createRow(r++), s, l.get("finance.branch"), l.get("finance.shifts"), l.get("finance.over"),
                    l.get("finance.short"), l.get("finance.net"), l.get("finance.flagged"), l.get("finance.review"));
            for (var b : f.registers()) {
                Row row = sh.createRow(r++);
                row.createCell(0).setCellValue(b.branchName());
                num(row, 1, b.shifts(), s.integer);
                num(row, 2, b.over().doubleValue(), s.money);
                num(row, 3, b.shortage().doubleValue(), s.money);
                num(row, 4, b.over().subtract(b.shortage()).doubleValue(), s.money);
                num(row, 5, b.flagged(), s.integer);
                num(row, 6, b.awaitingReview(), s.integer);
            }
        }
        r += 1;
        sh.createRow(r).createCell(0).setCellValue(l.get("finance.note"));
        widths(sh, 8);
        sh.setColumnWidth(0, 7000);
    }

    private void inventorySheet(XSSFWorkbook wb, Styles s, ReportData d, Labels l) {
        Sheet sh = wb.createSheet(l.get("sheet.inventory"));
        var inv = d.inventory();
        if (inv == null) {
            sh.createRow(0).createCell(0).setCellValue(l.get("inventory.unavailable"));
            return;
        }
        int r = 0;
        r = kv(sh, s, r, l.get("inventory.products"), inv.products(), s.integer);
        r = kv(sh, s, r, l.get("inventory.units"), inv.units(), s.integer);
        r = kv(sh, s, r, l.get("inventory.value"), inv.value().doubleValue(), s.money);
        r = kv(sh, s, r, l.get("inventory.out"), inv.outOfStock(), s.integer);
        r += 1;
        head(sh.createRow(r++), s, l.get("sku"), l.get("product"), l.get("onhand"), l.get("minlevel"));
        for (var low : inv.lowStock()) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(low.sku());
            row.createCell(1).setCellValue(low.name());
            num(row, 2, low.onHand(), s.integer);
            num(row, 3, low.minLevel(), s.integer);
        }
        var conv = inv.conversions();
        if (conv != null && conv.count() > 0) {
            r += 1;
            Row title = sh.createRow(r++);
            title.createCell(0).setCellValue(l.get("conversions"));
            sh.createRow(r++).createCell(0).setCellValue(l.get("conversions.note"));
            r = kv(sh, s, r, l.get("conversions.count"), conv.count(), s.integer);
            r = kv(sh, s, r, l.get("conversions.cases"), conv.cases(), s.integer);
            r = kv(sh, s, r, l.get("conversions.units"), conv.unitsAdded(), s.integer);
            head(sh.createRow(r++), s, l.get("conv.number"), l.get("product"), l.get("conv.cases"), l.get("conv.perCase"),
                    l.get("conv.units"), l.get("conv.user"), l.get("conv.date"));
            for (var c : conv.rows()) {
                Row row = sh.createRow(r++);
                row.createCell(0).setCellValue(c.number());
                row.createCell(1).setCellValue(c.sku() + " - " + c.name());
                num(row, 2, c.cases(), s.integer);
                num(row, 3, c.unitsPerCase(), s.integer);
                num(row, 4, c.unitsAdded(), s.integer);
                row.createCell(5).setCellValue(c.performedBy());
                row.createCell(6).setCellValue(c.date());
            }
        }
        widths(sh, 7);
        sh.setColumnWidth(0, 7000);
        sh.setColumnWidth(1, 9000);
    }

    // ------------------------------------------------------------------ helpers
    private int kv(Sheet sh, Styles s, int r, String label, double value, CellStyle style) {
        Row row = sh.createRow(r);
        row.createCell(0).setCellValue(label);
        num(row, 1, value, style);
        return r + 1;
    }

    private void head(Row row, Styles s, String... texts) {
        for (int i = 0; i < texts.length; i++) {
            var c = row.createCell(i);
            c.setCellValue(texts[i]);
            c.setCellStyle(s.header);
        }
    }

    private void num(Row row, int col, double value, CellStyle style) {
        var c = row.createCell(col);
        c.setCellValue(value);
        c.setCellStyle(style);
    }

    private void widths(Sheet sh, int cols) {
        for (int i = 0; i < cols; i++) {
            sh.setColumnWidth(i, 4800);
        }
    }

    private static final class Styles {
        final CellStyle header;
        final CellStyle title;
        final CellStyle company;
        final CellStyle money;
        final CellStyle integer;
        final CellStyle percent;
        final CellStyle rate;

        Styles(XSSFWorkbook wb, java.awt.Color accent, String currency) {
            DataFormat df = wb.createDataFormat();
            String sym = "\"" + (currency == null || currency.isBlank() ? "USD" : currency.toUpperCase()).replace("USD", "$") + "\"";
            var bold = wb.createFont();
            bold.setBold(true);
            var white = wb.createFont();
            white.setBold(true);
            white.setColor(IndexedColors.WHITE.getIndex());
            var big = wb.createFont();
            big.setBold(true);
            big.setFontHeightInPoints((short) 16);

            header = wb.createCellStyle();
            header.setFont(white);
            if (accent != null) {
                ((XSSFCellStyle) header).setFillForegroundColor(new XSSFColor(accent, null));
            } else {
                header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            }
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setBorderBottom(BorderStyle.THIN);

            var companyFont = (org.apache.poi.xssf.usermodel.XSSFFont) wb.createFont();
            companyFont.setBold(true);
            companyFont.setFontHeightInPoints((short) 20);
            if (accent != null) {
                companyFont.setColor(new XSSFColor(accent, null));
            }
            company = wb.createCellStyle();
            company.setFont(companyFont);

            title = wb.createCellStyle();
            title.setFont(big);

            money = wb.createCellStyle();
            money.setDataFormat(df.getFormat(sym + "#,##0.00;[Red]-" + sym + "#,##0.00"));
            integer = wb.createCellStyle();
            integer.setDataFormat(df.getFormat("#,##0"));
            rate = wb.createCellStyle();
            rate.setDataFormat(df.getFormat("0.00000000"));
            percent = wb.createCellStyle();
            percent.setDataFormat(df.getFormat("0.0%"));
        }
    }
}
