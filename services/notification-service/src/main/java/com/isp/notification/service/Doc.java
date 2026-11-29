package com.isp.notification.service;

import java.util.List;

/** Builds the HTML and the plain-text version of an email at the same time. Every text is escaped. */
final class Doc {

    private final StringBuilder html = new StringBuilder();
    private final StringBuilder text = new StringBuilder();

    Doc p(String s) {
        html.append("<p style=\"margin:0 0 14px\">").append(esc(s)).append("</p>");
        text.append(s).append("\n\n");
        return this;
    }

    Doc h(String s) {
        html.append("<h3 style=\"margin:18px 0 8px;color:#1f3a5f\">").append(esc(s)).append("</h3>");
        text.append(s).append("\n");
        return this;
    }

    /** First column left-aligned, the others right-aligned. */
    Doc table(List<String> headers, List<List<String>> rows) {
        html.append("<table style=\"border-collapse:collapse;width:100%;margin:0 0 14px\">");
        if (headers != null) {
            html.append("<tr>");
            for (int i = 0; i < headers.size(); i++) {
                html.append("<th style=\"background:#1f3a5f;color:#fff;padding:6px 8px;text-align:")
                        .append(i == 0 ? "left" : "right").append("\">").append(esc(headers.get(i))).append("</th>");
            }
            html.append("</tr>");
            text.append(String.join(" | ", headers)).append("\n");
        }
        for (List<String> row : rows) {
            html.append("<tr>");
            for (int i = 0; i < row.size(); i++) {
                html.append("<td style=\"padding:6px 8px;border-bottom:1px solid #e3e8ef;text-align:")
                        .append(i == 0 ? "left" : "right").append("\">").append(esc(row.get(i))).append("</td>");
            }
            html.append("</tr>");
            text.append(String.join(" | ", row)).append("\n");
        }
        html.append("</table>");
        text.append("\n");
        return this;
    }

    String text(String footer) {
        return text + "--\n" + footer + "\n";
    }

    String html(String title, String footer) {
        return "<!DOCTYPE html><html><body style=\"margin:0;background:#f2f5f9;font-family:Arial,Helvetica,sans-serif;"
                + "color:#222\"><div style=\"max-width:620px;margin:0 auto;padding:20px\">"
                + "<div style=\"background:#1f3a5f;color:#fff;padding:16px 20px;font-size:18px;font-weight:bold\">"
                + esc(title) + "</div><div style=\"background:#fff;padding:20px\">" + html
                + "</div><div style=\"color:#777;font-size:12px;padding:12px 4px\">" + esc(footer)
                + "</div></div></body></html>";
    }

    /** Escapes only the characters that matter in HTML. Accents stay as they are (the mail is sent as UTF-8). */
    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
