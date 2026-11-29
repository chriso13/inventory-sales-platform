package com.isp.reporting.render;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.ResourceBundle;

/** Texts and number formats of a report in one language (en or fr). Amounts are in US dollars unless withCurrency() says otherwise. */
public final class Labels {

    private final ResourceBundle bundle;
    private final Locale locale;
    private final boolean french;
    private final String currency;

    private Labels(Labels base, String currency) {
        this.bundle = base.bundle;
        this.locale = base.locale;
        this.french = base.french;
        this.currency = currency == null || currency.isBlank() ? "USD" : currency.toUpperCase();
    }

    /** The same texts with amounts shown in another currency ($ for USD, the code for any other). */
    public Labels withCurrency(String code) {
        return new Labels(this, code);
    }

    private String symbol() {
        return "USD".equals(currency) ? "$" : currency;
    }

    private Labels(String language) {
        this.currency = "USD";
        this.french = "fr".equalsIgnoreCase(language);
        this.locale = french ? Locale.FRENCH : Locale.ENGLISH;
        // no fallback to the JVM default language: an English report must stay English on a French computer
        this.bundle = ResourceBundle.getBundle("report-labels", locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    public static Labels of(String language) {
        return new Labels(language);
    }

    public String get(String key) {
        return bundle.getString(key);
    }

    public Locale locale() {
        return locale;
    }

    /** 1 234,50 $ (fr) or $1,234.50 (en). Plain spaces only, so the built-in PDF font can print it. */
    public String money(BigDecimal v) {
        BigDecimal x = v == null ? BigDecimal.ZERO : v;
        DecimalFormat f = number(2);
        String s = f.format(x.abs());
        String sign = x.signum() < 0 ? "-" : "";
        return french ? sign + s + " " + symbol() : sign + symbol() + ("$".equals(symbol()) ? "" : " ") + s;
    }

    /** An amount in a given currency code (bills are in their own currency): 1,234.50 EUR (en) or 1 234,50 EUR (fr). */
    public String amount(BigDecimal v, String currencyCode) {
        BigDecimal x = v == null ? BigDecimal.ZERO : v;
        return (x.signum() < 0 ? "-" : "") + number(2).format(x.abs()) + " " + currencyCode;
    }

    /** Whole dollars for chart axes: $1,234 (en) or 1 234 $ (fr). */
    public String moneyShort(double v) {
        String s = number(0).format(Math.abs(Math.round(v)));
        String sign = v < 0 && Math.round(v) != 0 ? "-" : "";
        return french ? sign + s + " " + symbol() : sign + symbol() + ("$".equals(symbol()) ? "" : " ") + s;
    }

    public String integer(long v) {
        return number(0).format(v);
    }

    public String percent(BigDecimal v) {
        return number(1).format(v == null ? BigDecimal.ZERO : v) + (french ? " %" : "%");
    }

    public String date(LocalDate d) {
        return d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale));
    }

    public String period(LocalDate start, LocalDate end) {
        return date(start) + " - " + date(end);
    }

    private DecimalFormat number(int decimals) {
        DecimalFormatSymbols s = new DecimalFormatSymbols(locale);
        s.setGroupingSeparator(french ? ' ' : ',');
        s.setDecimalSeparator(french ? ',' : '.');
        DecimalFormat f = new DecimalFormat(decimals == 0 ? "#,##0" : "#,##0." + "0".repeat(decimals), s);
        f.setGroupingUsed(true);
        return f;
    }

    /** Percentage change of a figure against the previous period; null when there is no base to compare to. */
    public static BigDecimal change(BigDecimal now, BigDecimal before) {
        if (before == null || before.signum() == 0) {
            return null;
        }
        return now.subtract(before).multiply(BigDecimal.valueOf(100))
                .divide(before.abs(), 1, java.math.RoundingMode.HALF_UP);
    }

    public String changeText(BigDecimal now, BigDecimal before) {
        BigDecimal c = change(now, before);
        if (c == null) {
            return "-";
        }
        return (c.signum() > 0 ? "+" : "") + percent(c);
    }
}
