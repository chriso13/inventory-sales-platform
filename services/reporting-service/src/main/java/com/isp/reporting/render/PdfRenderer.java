package com.isp.reporting.render;

import com.isp.reporting.service.ReportData;
import com.isp.reporting.service.ReportData.Summary;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Component
public class PdfRenderer {

    private static final Color BAND = new Color(0xF2, 0xF5, 0xF9);
    private static final Font TH = new Font(Font.HELVETICA, 9, Font.BOLD, Color.WHITE);
    private static final Font TD = new Font(Font.HELVETICA, 9, Font.NORMAL, Color.BLACK);
    private static final Font TDB = new Font(Font.HELVETICA, 9, Font.BOLD, Color.BLACK);
    private static final Font SMALL = new Font(Font.HELVETICA, 8, Font.ITALIC, Color.GRAY);

    /** Colour-dependent fonts of one report (the accent colour comes from the chosen header). */
    private record Style(Color accent, Font h1, Font h2) {
        static Style of(Color accent) {
            return new Style(accent, new Font(Font.HELVETICA, 20, Font.BOLD, accent),
                    new Font(Font.HELVETICA, 13, Font.BOLD, accent));
        }
    }

    /** Report without a header block (the layout used before headers existed). */
    public byte[] render(ReportData d, String title, String language, LocalDateTime generatedAt) {
        return render(d, title, language, generatedAt, null);
    }

    /** @param header the company block printed on top and the footer text; null = none */
    public byte[] render(ReportData d, String title, String language, LocalDateTime generatedAt, HeaderInfo header) {
        Labels l = Labels.of(language).withCurrency(d.currency());
        Style st = Style.of(header != null ? header.accent() : HeaderInfo.DEFAULT_ACCENT);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 40, 40, 40, 48);
        try {
            PdfWriter writer = PdfWriter.getInstance(doc, out);
            writer.setPageEvent(new Footer(header != null ? header.footerText() : null, l.get("page")));
            doc.addTitle(title);
            doc.addCreator("Chrisoflow");
            doc.open();

            if (header != null) {
                headerBand(doc, header, st);
            }
            doc.add(new Paragraph(title, st.h1()));
            Paragraph meta = new Paragraph(l.get("period") + ": " + l.period(d.start(), d.end()) + "     "
                    + l.get("generated") + ": " + l.date(generatedAt.toLocalDate())
                    + (d.scopeName() != null ? "     " + l.get("branch") + ": " + d.scopeName() : ""), TD);
            meta.setSpacingAfter(12);
            doc.add(meta);

            summary(doc, d, l, st);
            branches(doc, d, l, st);
            trend(doc, writer, d, l, st);
            products(doc, writer, d, l, st);
            payments(doc, writer, d, l, st);
            credit(doc, writer, d, l, st);
            finance(doc, d, l, st);
            inventory(doc, d, l, st);

            Paragraph note = new Paragraph(l.get("note"), SMALL);
            note.setSpacingBefore(14);
            doc.add(note);
            doc.close();
        } catch (DocumentException e) {
            throw new IllegalStateException("PDF could not be built", e);
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------------ header band and footer
    private void headerBand(Document doc, HeaderInfo h, Style st) throws DocumentException {
        PdfPTable t = new PdfPTable(1);
        t.setWidthPercentage(100);
        PdfPCell c = new PdfPCell();
        c.setBackgroundColor(st.accent());
        c.setBorderWidth(0);
        c.setPadding(14);
        c.addElement(new Paragraph(h.companyName(), new Font(Font.HELVETICA, 18, Font.BOLD, Color.WHITE)));
        addLine(c, h.tagline(), new Font(Font.HELVETICA, 10, Font.ITALIC, Color.WHITE));
        addLine(c, h.address(), new Font(Font.HELVETICA, 8, Font.NORMAL, Color.WHITE));
        addLine(c, h.contact(), new Font(Font.HELVETICA, 8, Font.NORMAL, Color.WHITE));
        t.addCell(c);
        t.setSpacingAfter(14);
        doc.add(t);
    }

    private static void addLine(PdfPCell cell, String text, Font font) {
        if (text != null && !text.isBlank()) {
            cell.addElement(new Paragraph(text, font));
        }
    }

    /** Footer text on the left and "Page n" on the right of every page. */
    private static final class Footer extends PdfPageEventHelper {
        private final String text;
        private final String pageWord;

        Footer(String text, String pageWord) {
            this.text = text;
            this.pageWord = pageWord;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            try {
                BaseFont font = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, false);
                PdfContentByte cb = writer.getDirectContent();
                Rectangle page = document.getPageSize();
                float y = document.bottomMargin() - 22;
                cb.setColorStroke(Color.LIGHT_GRAY);
                cb.setLineWidth(0.4f);
                cb.moveTo(document.leftMargin(), y + 12);
                cb.lineTo(page.getWidth() - document.rightMargin(), y + 12);
                cb.stroke();
                cb.beginText();
                cb.setFontAndSize(font, 8);
                cb.setColorFill(Color.GRAY);
                if (text != null && !text.isBlank()) {
                    cb.showTextAligned(PdfContentByte.ALIGN_LEFT, text, document.leftMargin(), y, 0);
                }
                cb.showTextAligned(PdfContentByte.ALIGN_RIGHT, pageWord + " " + writer.getPageNumber(),
                        page.getWidth() - document.rightMargin(), y, 0);
                cb.endText();
            } catch (DocumentException | IOException e) {
                throw new IllegalStateException("PDF footer could not be drawn", e);
            }
        }
    }

    // ------------------------------------------------------------------ sections
    private void summary(Document doc, ReportData d, Labels l, Style st) throws DocumentException {
        section(doc, l.get("summary"), st);
        PdfPTable t = table(new float[]{3.2f, 2, 2, 1.4f});
        header(t, st, "", l.get("current"), l.get("previous"), l.get("change"));
        Summary c = d.summary();
        Summary p = d.previous();
        row(t, 0, l.get("orders"), l.integer(c.orders()), l.integer(p.orders()),
                l.changeText(BigDecimal.valueOf(c.orders()), BigDecimal.valueOf(p.orders())));
        money(t, 1, l, l.get("gross"), c.grossSales(), p.grossSales());
        money(t, 2, l, l.get("discounts"), c.discounts(), p.discounts());
        money(t, 3, l, l.get("returns"), c.returnedRevenue(), p.returnedRevenue());
        money(t, 4, l, l.get("net"), c.netSales(), p.netSales());
        money(t, 5, l, l.get("cogs"), c.cogs(), p.cogs());
        money(t, 6, l, l.get("profit"), c.grossProfit(), p.grossProfit());
        row(t, 7, l.get("margin"), l.percent(c.marginPct()), l.percent(p.marginPct()), "");
        money(t, 8, l, l.get("tax"), c.tax(), p.tax());
        money(t, 9, l, l.get("collected"), c.totalCollected(), p.totalCollected());
        money(t, 10, l, l.get("refunds"), c.refunds(), p.refunds());
        money(t, 11, l, l.get("average"), c.averageOrder(), p.averageOrder());
        doc.add(t);
    }

    /** Overall report only: each branch in the report currency, with the rate that was used. */
    private void branches(Document doc, ReportData d, Labels l, Style st) throws DocumentException {
        if (d.branches().isEmpty()) {
            return;
        }
        section(doc, l.get("section.branches") + " (" + d.currency() + ")", st);
        PdfPTable t = table(new float[]{2.6f, 1.2f, 1.4f, 1.2f, 2f, 2f, 2f});
        header(t, st, l.get("branch"), l.get("currency"), l.get("rate"), l.get("orders"), l.get("net"),
                l.get("profit"), l.get("collected"));
        int i = 0;
        for (var b : d.branches()) {
            cells(t, i++, false, b.name(), b.currency(), b.rate().stripTrailingZeros().toPlainString(),
                    l.integer(b.orders()), l.money(b.netSales()), l.money(b.grossProfit()), l.money(b.totalCollected()));
        }
        doc.add(t);
        Paragraph note = new Paragraph(l.get("branches.note") + " " + d.currency(), SMALL);
        note.setSpacingBefore(4);
        doc.add(note);
    }

    private void trend(Document doc, PdfWriter w, ReportData d, Labels l, Style st) throws DocumentException {
        section(doc, l.get(d.trendByMonth() ? "trend.month" : "trend.day"), st);
        if (d.summary().orders() == 0 && d.summary().returnedRevenue().signum() == 0) {
            doc.add(new Paragraph(l.get("nodata"), TD));
            return;
        }
        List<String> labels = d.trend().stream().map(ReportData.TrendRow::label).toList();
        List<Double> values = d.trend().stream().map(r -> r.net().doubleValue()).toList();
        chart(doc, w, labels, values, l.get("net"), st, l);

        PdfPTable t = table(new float[]{1.6f, 1, 1.6f, 1.4f, 1.4f, 1.6f, 1.6f});
        header(t, st, l.get(d.trendByMonth() ? "month" : "date"), l.get("orders"), l.get("gross"), l.get("discounts"),
                l.get("returns"), l.get("net"), l.get("profit"));
        int i = 0;
        for (var r : d.trend()) {
            cells(t, i++, false, r.label(), l.integer(r.orders()), l.money(r.gross()), l.money(r.discounts()),
                    l.money(r.returns()), l.money(r.net()), l.money(r.profit()));
        }
        doc.add(t);
    }

    private void products(Document doc, PdfWriter w, ReportData d, Labels l, Style st) throws DocumentException {
        if (d.topProducts().isEmpty()) {
            return;
        }
        section(doc, l.get("products"), st);
        List<String> labels = d.topProducts().stream().limit(8).map(ReportData.ProductRow::sku).toList();
        List<Double> values = d.topProducts().stream().limit(8).map(p -> p.revenue().doubleValue()).toList();
        chart(doc, w, labels, values, l.get("revenue"), st, l);

        PdfPTable t = table(new float[]{1.4f, 3, 1, 1.6f, 1.6f, 1.6f});
        header(t, st, l.get("sku"), l.get("product"), l.get("units"), l.get("revenue"), l.get("cost"), l.get("profit"));
        int i = 0;
        for (var p : d.topProducts()) {
            cells(t, i++, false, p.sku(), p.name(), l.integer(p.units()), l.money(p.revenue()), l.money(p.cost()),
                    l.money(p.profit()));
        }
        doc.add(t);
    }

    private void payments(Document doc, PdfWriter w, ReportData d, Labels l, Style st) throws DocumentException {
        section(doc, l.get("payments"), st);
        if (d.payments().stream().anyMatch(p -> p.amount().signum() != 0)) {
            List<String> labels = d.payments().stream().map(p -> l.get("method." + p.method())).toList();
            List<Double> values = d.payments().stream().map(p -> p.amount().doubleValue()).toList();
            chart(doc, w, labels, values, l.get("amount"), st, l);
        }
        PdfPTable t = table(new float[]{3, 1.5f, 2});
        header(t, st, l.get("method"), l.get("count"), l.get("amount"));
        int i = 0;
        for (var p : d.payments()) {
            cells(t, i++, false, l.get("method." + p.method()), l.integer(p.count()), l.money(p.amount()));
        }
        doc.add(t);
    }

    private void credit(Document doc, PdfWriter w, ReportData d, Labels l, Style st) throws DocumentException {
        section(doc, l.get("credit"), st);
        var c = d.credit();
        if (c == null) {
            doc.add(new Paragraph(l.get("credit.unavailable"), TD));
            return;
        }
        PdfPTable t = table(new float[]{4, 2});
        header(t, st, "", "");
        cells(t, 0, false, l.get("credit.accounts"), l.integer(c.accounts()));
        cells(t, 1, false, l.get("credit.extended"), l.money(c.totalCreditExtended()));
        cells(t, 2, false, l.get("credit.purchases") + " (" + l.integer(c.purchaseCount()) + ")",
                l.money(c.creditPurchases()));
        cells(t, 3, false, l.get("credit.repayments") + " (" + l.integer(c.repaymentCount()) + ")",
                l.money(c.repayments()));
        cells(t, 4, true, l.get("credit.outstanding"), l.money(c.outstandingAtEnd()));
        cells(t, 5, false, l.get("credit.available"), l.money(c.availableAtEnd()));
        doc.add(t);

        chart(doc, w, List.of(l.get("credit.flow.issued"), l.get("credit.flow.repaid"),
                        l.get("credit.flow.outstanding")),
                List.of(c.creditPurchases().doubleValue(), c.repayments().doubleValue(),
                        c.outstandingAtEnd().doubleValue()), l.get("credit.flow"), st, l);

        if (!c.utilization().isEmpty()) {
            Paragraph p = new Paragraph(l.get("credit.util"), st.h2());
            p.setSpacingBefore(8);
            p.setSpacingAfter(4);
            doc.add(p);
            var top = c.utilization().stream().limit(8).toList();
            Image img = PdfCharts.columns(w, top.stream().map(ReportData.CreditUtilizationRow::accountNumber).toList(),
                    top.stream().map(r -> r.utilizationPercent().doubleValue()).toList(), st.accent(), 515, 150,
                    v -> l.percent(BigDecimal.valueOf(v)));
            img.setSpacingAfter(6);
            doc.add(new Paragraph(l.get("credit.util.chart"), SMALL));
            doc.add(img);
            PdfPTable u = table(new float[]{2.6f, 1.6f, 1.6f, 1.6f, 1.2f});
            header(u, st, l.get("credit.customer"), l.get("credit.account"), l.get("credit.limit"),
                    l.get("credit.owed"), l.get("credit.percent"));
            int i = 0;
            for (var r : c.utilization()) {
                cells(u, i++, false, r.customerName(), r.accountNumber(), l.money(r.creditLimit()),
                        l.money(r.outstanding()), l.percent(r.utilizationPercent()));
            }
            doc.add(u);
        }

        Paragraph od = new Paragraph(l.get("credit.overdue"), st.h2());
        od.setSpacingBefore(8);
        od.setSpacingAfter(4);
        doc.add(od);
        if (c.overdue().isEmpty()) {
            doc.add(new Paragraph(l.get("credit.overdue.none"), TD));
        } else {
            PdfPTable o = table(new float[]{2.6f, 1.6f, 1.6f, 1.6f, 1.2f});
            header(o, st, l.get("credit.customer"), l.get("credit.account"), l.get("credit.overdue"),
                    l.get("credit.oldest"), l.get("credit.days"));
            int i = 0;
            for (var r : c.overdue()) {
                cells(o, i++, false, r.customerName(), r.accountNumber(), l.money(r.overdueAmount()),
                        l.date(r.oldestDueDate()), l.integer(r.daysOverdue()));
            }
            doc.add(o);
        }

        Paragraph hp = new Paragraph(l.get("credit.history"), st.h2());
        hp.setSpacingBefore(8);
        hp.setSpacingAfter(4);
        doc.add(hp);
        if (c.payments().isEmpty()) {
            doc.add(new Paragraph(l.get("credit.history.none"), TD));
        } else {
            PdfPTable h = table(new float[]{1.4f, 1.8f, 2.4f, 1.2f, 1.5f, 1.5f});
            header(h, st, l.get("date"), l.get("credit.reference"), l.get("credit.customer"), l.get("method"),
                    l.get("amount"), l.get("credit.remaining"));
            int i = 0;
            for (var r : c.payments()) {
                cells(h, i++, false, l.date(r.date()), r.reference(), r.customerName(),
                        l.get("method." + r.method()), l.money(r.amount()), l.money(r.remainingAfter()));
            }
            doc.add(h);
        }
        Paragraph n = new Paragraph(l.get("credit.note"), SMALL);
        n.setSpacingBefore(6);
        doc.add(n);
    }

    /** Payables, receivables and cash registers; only the overall report has it. */
    private void finance(Document doc, ReportData d, Labels l, Style st) throws DocumentException {
        var f = d.finance();
        if (f == null) {
            return;
        }
        section(doc, l.get("finance"), st);
        if (f.payables() == null || f.receivables() == null || f.registers() == null) {
            doc.add(new Paragraph(l.get("finance.unavailable"), TD));
        }
        sub(doc, l.get("finance.payables"), st);
        if (f.payables() != null) {
            if (f.payables().isEmpty()) {
                doc.add(new Paragraph(l.get("finance.payables.none"), TD));
            } else {
                PdfPTable t = table(new float[]{1.0f, 1.4f, 1.4f, 1.4f, 1.4f, 1.4f, 1.6f, 0.8f});
                header(t, st, l.get("finance.currency"), l.get("finance.notdue"), l.get("finance.d30"),
                        l.get("finance.d60"), l.get("finance.d90"), l.get("finance.o90"), l.get("finance.total"),
                        l.get("finance.bills"));
                int i = 0;
                for (var p : f.payables()) {
                    String c = p.currency();
                    cells(t, i++, false, c, l.amount(p.notDue(), c), l.amount(p.days1to30(), c),
                            l.amount(p.days31to60(), c), l.amount(p.days61to90(), c), l.amount(p.over90(), c),
                            l.amount(p.total(), c), l.integer(p.bills()));
                }
                doc.add(t);
            }
        }
        sub(doc, l.get("finance.receivables"), st);
        if (f.receivables() != null) {
            var r = f.receivables();
            if (r.purchases() == 0) {
                doc.add(new Paragraph(l.get("finance.receivables.none"), TD));
            } else {
                PdfPTable t = table(new float[]{1.4f, 1.4f, 1.4f, 1.4f, 1.4f, 1.6f, 0.9f});
                header(t, st, l.get("finance.notdue"), l.get("finance.d30"), l.get("finance.d60"),
                        l.get("finance.d90"), l.get("finance.o90"), l.get("finance.total"), l.get("finance.purchases"));
                cells(t, 0, false, l.money(r.notDue()), l.money(r.days1to30()), l.money(r.days31to60()),
                        l.money(r.days61to90()), l.money(r.over90()), l.money(r.total()), l.integer(r.purchases()));
                doc.add(t);
            }
        }
        sub(doc, l.get("finance.registers"), st);
        if (f.registers() != null) {
            if (f.registers().isEmpty()) {
                doc.add(new Paragraph(l.get("finance.registers.none"), TD));
            } else {
                PdfPTable t = table(new float[]{2.4f, 0.9f, 1.4f, 1.4f, 1.4f, 1.0f, 1.2f});
                header(t, st, l.get("finance.branch"), l.get("finance.shifts"), l.get("finance.over"),
                        l.get("finance.short"), l.get("finance.net"), l.get("finance.flagged"),
                        l.get("finance.review"));
                int i = 0;
                for (var b : f.registers()) {
                    cells(t, i++, false, b.branchName(), l.integer(b.shifts()), l.money(b.over()),
                            l.money(b.shortage()), l.money(b.over().subtract(b.shortage())), l.integer(b.flagged()),
                            l.integer(b.awaitingReview()));
                }
                doc.add(t);
            }
        }
        Paragraph n = new Paragraph(l.get("finance.note"), SMALL);
        n.setSpacingBefore(6);
        doc.add(n);
    }

    private void sub(Document doc, String text, Style st) throws DocumentException {
        Paragraph p = new Paragraph(text, st.h2());
        p.setSpacingBefore(8);
        p.setSpacingAfter(4);
        doc.add(p);
    }

    private void inventory(Document doc, ReportData d, Labels l, Style st) throws DocumentException {
        section(doc, l.get("inventory"), st);
        var inv = d.inventory();
        if (inv == null) {
            doc.add(new Paragraph(l.get("inventory.unavailable"), TD));
            return;
        }
        PdfPTable t = table(new float[]{3, 2});
        header(t, st, "", "");
        cells(t, 0, false, l.get("inventory.products"), l.integer(inv.products()));
        cells(t, 1, false, l.get("inventory.units"), l.integer(inv.units()));
        cells(t, 2, false, l.get("inventory.value"), l.money(inv.value()));
        cells(t, 3, false, l.get("inventory.out"), l.integer(inv.outOfStock()));
        doc.add(t);
        if (!inv.lowStock().isEmpty()) {
            Paragraph p = new Paragraph(l.get("lowstock"), st.h2());
            p.setSpacingBefore(8);
            p.setSpacingAfter(4);
            doc.add(p);
            PdfPTable low = table(new float[]{1.6f, 3.4f, 1, 1});
            header(low, st, l.get("sku"), l.get("product"), l.get("onhand"), l.get("minlevel"));
            int i = 0;
            for (var r : inv.lowStock()) {
                cells(low, i++, false, r.sku(), r.name(), l.integer(r.onHand()), l.integer(r.minLevel()));
            }
            doc.add(low);
        }
        var conv = inv.conversions();
        if (conv != null && conv.count() > 0) {
            Paragraph p = new Paragraph(l.get("conversions"), st.h2());
            p.setSpacingBefore(8);
            p.setSpacingAfter(2);
            doc.add(p);
            doc.add(new Paragraph(l.get("conversions.note"), TD));
            PdfPTable sum = table(new float[]{3, 2});
            header(sum, st, "", "");
            cells(sum, 0, false, l.get("conversions.count"), l.integer(conv.count()));
            cells(sum, 1, false, l.get("conversions.cases"), l.integer(conv.cases()));
            cells(sum, 2, false, l.get("conversions.units"), l.integer(conv.unitsAdded()));
            doc.add(sum);
            PdfPTable rows = table(new float[]{1.6f, 3.2f, 0.9f, 1f, 1f, 1.4f, 1.6f});
            header(rows, st, l.get("conv.number"), l.get("product"), l.get("conv.cases"), l.get("conv.perCase"),
                    l.get("conv.units"), l.get("conv.user"), l.get("conv.date"));
            int n = 0;
            for (var c : conv.rows()) {
                cells(rows, n++, false, c.number(), c.sku() + " - " + c.name(), l.integer(c.cases()),
                        l.integer(c.unitsPerCase()), l.integer(c.unitsAdded()), c.performedBy(), c.date());
            }
            doc.add(rows);
        }
    }

    // ------------------------------------------------------------------ helpers
    private void chart(Document doc, PdfWriter w, List<String> labels, List<Double> values, String caption, Style st,
                       Labels l) throws DocumentException {
        if (labels.isEmpty()) {
            return;
        }
        Image img = PdfCharts.columns(w, labels, values, st.accent(), 515, 170, l::moneyShort);
        Paragraph cap = new Paragraph(caption, new Font(Font.HELVETICA, 8, Font.ITALIC, Color.GRAY));
        cap.setSpacingAfter(2);
        cap.setKeepTogether(true);
        doc.add(cap);
        img.setSpacingAfter(8);
        doc.add(img);
    }

    private void section(Document doc, String text, Style st) throws DocumentException {
        Paragraph p = new Paragraph(text, st.h2());
        p.setSpacingBefore(14);
        p.setSpacingAfter(6);
        p.setKeepTogether(true);
        doc.add(p);
    }

    private PdfPTable table(float[] widths) throws DocumentException {
        PdfPTable t = new PdfPTable(widths);
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        return t;
    }

    private void header(PdfPTable t, Style st, String... texts) {
        for (int i = 0; i < texts.length; i++) {
            PdfPCell c = new PdfPCell(new Phrase(texts[i], TH));
            c.setBackgroundColor(st.accent());
            c.setPadding(5);
            c.setBorderWidth(0);
            c.setHorizontalAlignment(i == 0 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            t.addCell(c);
        }
    }

    private void money(PdfPTable t, int index, Labels l, String label, BigDecimal now, BigDecimal before) {
        row(t, index, label, l.money(now), l.money(before), l.changeText(now, before));
    }

    private void row(PdfPTable t, int index, String... texts) {
        cells(t, index, false, texts);
    }

    private void cells(PdfPTable t, int index, boolean bold, String... texts) {
        for (int i = 0; i < texts.length; i++) {
            PdfPCell c = new PdfPCell(new Phrase(texts[i] == null ? "" : texts[i], bold ? TDB : TD));
            c.setPadding(4);
            c.setBorderWidth(0);
            c.setBorderWidthBottom(0.4f);
            c.setBorderColorBottom(Color.LIGHT_GRAY);
            if (index % 2 == 1) {
                c.setBackgroundColor(BAND);
            }
            c.setHorizontalAlignment(i == 0 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            t.addCell(c);
        }
    }
}
