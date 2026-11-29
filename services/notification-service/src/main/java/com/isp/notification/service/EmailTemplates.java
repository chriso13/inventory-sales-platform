package com.isp.notification.service;

import com.isp.messaging.events.Contracts.LowStockDetected;
import com.isp.messaging.events.Contracts.ReportReady;
import com.isp.messaging.events.Contracts.SaleCompleted;
import com.isp.messaging.events.Contracts.SaleCompletedLine;
import com.isp.notification.config.NotificationProperties;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The subject, HTML and text of every kind of email, in English or French. */
@Component
public class EmailTemplates {

    public record Content(String subject, String html, String text) { }

    private final MessageSource messages;
    private final ZoneId zone;

    public EmailTemplates(MessageSource messages, NotificationProperties props) {
        this.messages = messages;
        this.zone = props.zone();
    }

    private String m(Locale l, String code, Object... args) {
        return messages.getMessage(code, args, l);
    }

    private Content build(Locale l, String subject, String name, Doc doc) {
        String footer = m(l, "mail.footer");
        return new Content(subject, doc.html(subject, footer), doc.text(footer));
    }

    private Doc start(Locale l, String name) {
        Doc d = new Doc();
        d.p(name == null || name.isBlank() ? m(l, "mail.greeting.noname") : m(l, "mail.greeting", name));
        return d;
    }

    // ------------------------------------------------------------------ report
    public Content report(ReportReady r, String recipientName, String language) {
        Fmt f = new Fmt(language);
        Locale l = f.locale();
        String type = r.type();
        String period = f.period(r.periodStart(), r.periodEnd());
        Doc d = start(l, recipientName);
        d.p(m(l, "report.intro." + type, period));
        Map<String, String> h = r.highlights() == null ? Map.of() : r.highlights();
        List<List<String>> rows = new ArrayList<>();
        row(rows, m(l, "report.orders"), h.get("orders"));
        row(rows, m(l, "report.netSales"), h.get("netSales"));
        row(rows, m(l, "report.grossProfit"), h.get("grossProfit"));
        row(rows, m(l, "report.margin"), h.get("margin"));
        row(rows, m(l, "report.totalCollected"), h.get("totalCollected"));
        if (!rows.isEmpty()) {
            d.h(m(l, "report.highlights")).table(null, rows);
        }
        d.p(m(l, "report.attached"));
        return build(l, m(l, "report.subject." + type, period), recipientName, d);
    }

    private static void row(List<List<String>> rows, String label, String value) {
        if (value != null) {
            rows.add(List.of(label, value));
        }
    }

    // ------------------------------------------------------------------ low stock
    public Content lowStock(LowStockDetected e, String recipientName, String language) {
        Locale l = new Fmt(language).locale();
        Doc d = start(l, recipientName);
        d.p(m(l, "lowstock.intro", e.productName(), e.sku()));
        d.table(null, List.of(List.of(m(l, "lowstock.onhand"), String.valueOf(e.quantityOnHand())),
                List.of(m(l, "lowstock.min"), String.valueOf(e.minStockLevel()))));
        d.p(m(l, "lowstock.action"));
        return build(l, m(l, "lowstock.subject", e.productName(), e.sku()), recipientName, d);
    }

    // ------------------------------------------------------------------ receipt
    public Content receipt(SaleCompleted s, String customerName, String language) {
        Fmt f = new Fmt(language);
        Locale l = f.locale();
        Doc d = start(l, customerName);
        d.p(m(l, "receipt.intro", s.saleNumber(), f.dateTime(s.completedAt(), zone)));
        List<List<String>> rows = new ArrayList<>();
        for (SaleCompletedLine line : s.lines()) {
            BigDecimal amount = line.unitPrice().multiply(BigDecimal.valueOf(line.quantity()));
            rows.add(List.of(line.name(), String.valueOf(line.quantity()), f.money(line.unitPrice()), f.money(amount)));
        }
        d.table(List.of(m(l, "receipt.item"), m(l, "receipt.qty"), m(l, "receipt.price"), m(l, "receipt.amount")), rows);
        List<List<String>> totals = new ArrayList<>();
        totals.add(List.of(m(l, "receipt.subtotal"), f.money(s.subtotal())));
        if (s.discountAmount() != null && s.discountAmount().signum() > 0) {
            totals.add(List.of(m(l, "receipt.discount"), f.money(s.discountAmount().negate())));
        }
        totals.add(List.of(m(l, "receipt.tax"), f.money(s.taxAmount())));
        totals.add(List.of(m(l, "receipt.total"), f.money(s.total())));
        d.table(null, totals);
        d.p(m(l, "receipt.thanks"));
        return build(l, m(l, "receipt.subject", s.saleNumber()), customerName, d);
    }

    // ------------------------------------------------------------------ refund
    public Content refund(String saleNumber, BigDecimal amount, String customerName, String language) {
        Fmt f = new Fmt(language);
        Locale l = f.locale();
        Doc d = start(l, customerName);
        d.p(m(l, "refund.intro", f.money(amount), saleNumber));
        d.p(m(l, "refund.note"));
        return build(l, m(l, "refund.subject", saleNumber), customerName, d);
    }

    // ------------------------------------------------------------------ test
    public Content test(String language) {
        Locale l = new Fmt(language).locale();
        Doc d = new Doc();
        d.p(m(l, "test.body"));
        return build(l, m(l, "test.subject"), null, d);
    }
}
