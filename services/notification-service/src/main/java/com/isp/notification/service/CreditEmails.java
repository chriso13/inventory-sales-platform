package com.isp.notification.service;

import com.isp.messaging.events.Contracts.CreditAccountEvent;
import com.isp.messaging.events.Contracts.CreditLimitAlert;
import com.isp.messaging.events.Contracts.CreditPaymentEvent;
import com.isp.messaging.events.Contracts.CreditPaymentReminder;
import com.isp.messaging.events.Contracts.CreditPurchaseEvent;
import com.isp.notification.service.EmailTemplates.Content;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Subject, HTML and text of the emails about customer credit. {@code forManager} = the alert for the staff. */
@Component
public class CreditEmails {

    private final MessageSource messages;

    public CreditEmails(MessageSource messages) {
        this.messages = messages;
    }

    private String m(Locale l, String code, Object... args) {
        return messages.getMessage(code, args, l);
    }

    private Content build(Locale l, String subject, Doc d) {
        String footer = m(l, "mail.footer");
        return new Content(subject, d.html(subject, footer), d.text(footer));
    }

    private Doc start(Locale l, String name) {
        Doc d = new Doc();
        d.p(name == null || name.isBlank() ? m(l, "mail.greeting.noname") : m(l, "mail.greeting", name));
        return d;
    }

    private static void row(List<List<String>> rows, String label, String value) {
        if (value != null) {
            rows.add(List.of(label, value));
        }
    }

    public Content purchase(CreditPurchaseEvent p, String name, String language) {
        Fmt f = new Fmt(language);
        Locale l = f.locale();
        Doc d = start(l, name);
        d.p(m(l, "credit.purchase.intro", p.saleNumber(), f.money(p.amount())));
        List<List<String>> rows = new ArrayList<>();
        row(rows, m(l, "credit.row.amount"), f.money(p.amount()));
        row(rows, m(l, "credit.row.due"), p.dueDate() == null ? null : f.date(p.dueDate()));
        row(rows, m(l, "credit.row.balance"), f.money(p.outstanding()));
        row(rows, m(l, "credit.row.available"), f.money(p.available()));
        d.table(null, rows);
        return build(l, m(l, "credit.purchase.subject", p.saleNumber()), d);
    }

    public Content paymentReceived(CreditPaymentEvent p, String name, String language) {
        Fmt f = new Fmt(language);
        Locale l = f.locale();
        Doc d = start(l, name);
        d.p(m(l, "credit.payment.intro", f.money(p.amount()), p.reference()));
        List<List<String>> rows = new ArrayList<>();
        row(rows, m(l, "credit.row.amount"), f.money(p.amount()));
        row(rows, m(l, "credit.row.balance"), f.money(p.outstanding()));
        row(rows, m(l, "credit.row.available"), f.money(p.available()));
        d.table(null, rows);
        return build(l, m(l, "credit.payment.subject", p.reference()), d);
    }

    public Content paymentFailed(CreditPaymentEvent p, String name, String language, boolean forManager) {
        Fmt f = new Fmt(language);
        Locale l = f.locale();
        String reason = p.failureReason() == null ? "-" : p.failureReason();
        Doc d = start(l, name);
        if (forManager) {
            d.p(m(l, "credit.failed.manager", p.customerName(), f.money(p.amount()), p.reference(), reason));
        } else {
            d.p(m(l, "credit.failed.intro", f.money(p.amount()), p.reference(), reason));
        }
        List<List<String>> rows = new ArrayList<>();
        row(rows, m(l, "credit.row.balance"), f.money(p.outstanding()));
        row(rows, m(l, "credit.row.available"), f.money(p.available()));
        d.table(null, rows);
        return build(l, m(l, forManager ? "credit.failed.manager.subject" : "credit.failed.subject", p.reference()), d);
    }

    public Content limitAlert(CreditLimitAlert a, String name, String language, boolean forManager) {
        Fmt f = new Fmt(language);
        Locale l = f.locale();
        String level = a.level() >= 100 ? "100" : "80";
        Doc d = start(l, name);
        if (forManager) {
            d.p(m(l, "credit.alert.manager" + level, a.customerName(), a.accountNumber()));
        } else {
            d.p(m(l, "credit.alert.intro" + level));
        }
        List<List<String>> rows = new ArrayList<>();
        row(rows, m(l, "credit.row.limit"), f.money(a.creditLimit()));
        row(rows, m(l, "credit.row.balance"), f.money(a.outstanding()));
        row(rows, m(l, "credit.row.available"), f.money(a.available()));
        d.table(null, rows);
        String subject = forManager ? m(l, "credit.alert.manager.subject", a.customerName(), level)
                : m(l, "credit.alert.subject" + level);
        return build(l, subject, d);
    }

    /** kind: suspended or reactivated. */
    public Content account(String kind, CreditAccountEvent a, String name, String language, boolean forManager) {
        Fmt f = new Fmt(language);
        Locale l = f.locale();
        Doc d = start(l, name);
        String reason = a.reason() == null || a.reason().isBlank() ? "-" : a.reason();
        if (forManager) {
            d.p(m(l, "credit." + kind + ".manager", a.customerName(), a.accountNumber(), reason));
        } else {
            d.p(m(l, "credit." + kind + ".intro"));
        }
        List<List<String>> rows = new ArrayList<>();
        row(rows, m(l, "credit.row.balance"), f.money(a.outstanding()));
        row(rows, m(l, "credit.row.available"), f.money(a.available()));
        d.table(null, rows);
        String subject = forManager ? m(l, "credit." + kind + ".manager.subject", a.customerName())
                : m(l, "credit." + kind + ".subject");
        return build(l, subject, d);
    }

    public Content reminder(CreditPaymentReminder r, String name, String language) {
        Fmt f = new Fmt(language);
        Locale l = f.locale();
        Doc d = start(l, name);
        String key = r.overdue() ? "credit.reminder.overdue" : "credit.reminder";
        d.p(m(l, key + ".intro", r.saleNumber(), f.money(r.remaining()), f.date(r.dueDate())));
        return build(l, m(l, key + ".subject", r.saleNumber(), f.date(r.dueDate())), d);
    }
}
