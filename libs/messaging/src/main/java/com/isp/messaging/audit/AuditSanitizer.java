package com.isp.messaging.audit;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Secrets never reach the audit trail: values of sensitive keys are replaced before the event is written. */
public final class AuditSanitizer {
    private AuditSanitizer() { }

    static final String MASK = "***";
    private static final Pattern SENSITIVE =
            Pattern.compile("(?i).*(password|passwd|secret|token|authorization|apikey|api_key|cvv|cvc|cardnumber|card_number|pan|pin).*");
    private static final int MAX_TEXT = 2000;

    public static Map<String, Object> clean(Map<String, Object> in) {
        if (in == null) {
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        in.forEach((k, v) -> out.put(k, SENSITIVE.matcher(k.toLowerCase(Locale.ROOT)).matches() ? MASK : value(v)));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Object value(Object v) {
        if (v instanceof Map<?, ?> m) {
            return clean((Map<String, Object>) m);
        }
        if (v instanceof List<?> l) {
            return l.stream().map(AuditSanitizer::value).toList();
        }
        if (v instanceof String s && s.length() > MAX_TEXT) {
            return s.substring(0, MAX_TEXT) + "...";
        }
        return v;
    }

    /** Short text fields (summary, reason, label...). */
    public static String text(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.strip();
        if (t.isEmpty()) {
            return null;
        }
        return t.length() > max ? t.substring(0, max) : t;
    }
}
