package com.isp.notification.service;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

/** Number and date formats of an email: US dollars, en or fr. */
final class Fmt {

    private final boolean french;
    private final Locale locale;

    Fmt(String language) {
        this.french = "fr".equalsIgnoreCase(language);
        this.locale = french ? Locale.FRENCH : Locale.ENGLISH;
    }

    Locale locale() {
        return locale;
    }

    String money(BigDecimal v) {
        BigDecimal x = v == null ? BigDecimal.ZERO : v;
        DecimalFormatSymbols s = new DecimalFormatSymbols(locale);
        s.setGroupingSeparator(french ? ' ' : ',');
        s.setDecimalSeparator(french ? ',' : '.');
        String n = new DecimalFormat("#,##0.00", s).format(x.abs());
        String sign = x.signum() < 0 ? "-" : "";
        return french ? sign + n + " $" : sign + "$" + n;
    }

    String date(LocalDate d) {
        return d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale));
    }

    String period(String start, String end) {
        return date(LocalDate.parse(start)) + " - " + date(LocalDate.parse(end));
    }

    String dateTime(Instant at, ZoneId zone) {
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
                .format(at.atZone(zone));
    }
}
