package com.isp.reporting.render;

import com.isp.reporting.domain.ReportHeader;

import java.awt.Color;

/** What the renderers need from a header template. null means "no header block" (the layout used before headers existed). */
public record HeaderInfo(String companyName, String tagline, String address, String contact, String footerText,
                         Color accent) {

    public static final Color DEFAULT_ACCENT = new Color(0x1F, 0x3A, 0x5F);

    public static HeaderInfo from(ReportHeader h) {
        if (h == null) {
            return null;
        }
        return new HeaderInfo(h.getCompanyName(), h.getTagline(), h.getAddress(), h.getContact(), h.getFooterText(),
                parse(h.getAccentColor()));
    }

    /** "#RRGGBB" to a colour; anything unreadable gives the default blue. */
    public static Color parse(String hex) {
        try {
            if (hex != null && hex.matches("#[0-9A-Fa-f]{6}")) {
                return Color.decode(hex);
            }
        } catch (NumberFormatException ignored) {
            // fall through to the default
        }
        return DEFAULT_ACCENT;
    }
}
