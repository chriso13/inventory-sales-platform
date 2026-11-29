package com.isp.reporting.render;

import com.lowagie.text.DocumentException;
import com.lowagie.text.Image;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfTemplate;
import com.lowagie.text.pdf.PdfWriter;

import java.awt.Color;
import java.io.IOException;
import java.util.List;
import java.util.function.DoubleFunction;

/** Draws a column chart with plain PDF drawing commands (no image files, no fonts to install). Each column has its own colour. */
final class PdfCharts {

    private static final Color GRID = new Color(0xDD, 0xE3, 0xEA);
    private static final Color AXIS = new Color(0x55, 0x5F, 0x6B);
    private static final Color NEGATIVE = new Color(0xC0, 0x39, 0x2B);

    /** One colour per column, so every bar of every chart is told apart (cycles when there are more bars). No reds: red means a negative value. */
    static final Color[] PALETTE = {
            new Color(0x1F, 0x4E, 0x79), new Color(0x2E, 0x9E, 0x6B), new Color(0xE0, 0x8E, 0x0B), new Color(0x7B, 0x4F, 0xB5),
            new Color(0x16, 0x9C, 0xB8), new Color(0xD9, 0x6C, 0x9A), new Color(0x8A, 0x8D, 0x0F), new Color(0x4F, 0x5D, 0x75),
            new Color(0x0F, 0x7B, 0x6C), new Color(0xB8, 0x6A, 0x2C), new Color(0x5B, 0x8D, 0xEF), new Color(0x6A, 0x3D, 0x1E)
    };

    static Color colour(int index) {
        return PALETTE[Math.floorMod(index, PALETTE.length)];
    }

    private PdfCharts() { }

    /**
     * @param labels one per column; long ones are shortened, and with many columns only some are printed
     * @param values same length as labels
     * @param format how a value is printed on the axis and above a column
     */
    static Image columns(PdfWriter writer, List<String> labels, List<Double> values, Color bar, float width,
                         float height, DoubleFunction<String> format) throws DocumentException {
        try {
            BaseFont font = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, false);
            PdfContentByte cb = writer.getDirectContent();
            PdfTemplate t = cb.createTemplate(width, height);

            double dataMin = values.stream().mapToDouble(Double::doubleValue).min().orElse(0);
            double dataMax = values.stream().mapToDouble(Double::doubleValue).max().orElse(0);
            ChartScale scale = ChartScale.of(dataMin, dataMax, 5);
            List<Double> ticks = scale.ticks();

            float left = 62, right = 8, top = 14, bottom = 26;
            float plotW = width - left - right;
            float plotH = height - top - bottom;

            // grid lines and value axis
            t.setLineWidth(0.4f);
            for (double tick : ticks) {
                float y = bottom + (float) ((tick - scale.min) / (scale.max - scale.min)) * plotH;
                t.setColorStroke(GRID);
                t.moveTo(left, y);
                t.lineTo(left + plotW, y);
                t.stroke();
                t.setColorFill(AXIS);
                t.beginText();
                t.setFontAndSize(font, 7);
                t.showTextAligned(PdfContentByte.ALIGN_RIGHT, format.apply(tick), left - 4, y - 2.5f, 0);
                t.endText();
            }

            int n = values.size();
            float slot = plotW / n;
            float barW = Math.min(46f, slot * 0.68f);
            float zeroY = bottom + (float) ((0 - scale.min) / (scale.max - scale.min)) * plotH;
            int labelEvery = Math.max(1, (int) Math.ceil(n / 12.0));
            boolean valueLabels = n <= 10;

            for (int i = 0; i < n; i++) {
                double v = values.get(i);
                float x = left + slot * i + (slot - barW) / 2;
                float y = bottom + (float) ((v - scale.min) / (scale.max - scale.min)) * plotH;
                float y0 = Math.min(y, zeroY);
                float h = Math.max(0.6f, Math.abs(y - zeroY));
                t.setColorFill(v < 0 ? NEGATIVE : colour(i));
                t.rectangle(x, y0, barW, h);
                t.fill();

                t.setColorFill(AXIS);
                if (valueLabels && v != 0) {
                    t.beginText();
                    t.setFontAndSize(font, 7);
                    t.showTextAligned(PdfContentByte.ALIGN_CENTER, format.apply(v), x + barW / 2,
                            v >= 0 ? y + 2.5f : y - 8f, 0);
                    t.endText();
                }
                if (i % labelEvery == 0) {
                    t.beginText();
                    t.setFontAndSize(font, 7);
                    t.showTextAligned(PdfContentByte.ALIGN_CENTER, shorten(labels.get(i), slot * labelEvery),
                            x + barW / 2, bottom - 11, 0);
                    t.endText();
                }
            }

            // zero line on top of the bars
            t.setColorStroke(AXIS);
            t.setLineWidth(0.7f);
            t.moveTo(left, zeroY);
            t.lineTo(left + plotW, zeroY);
            t.stroke();

            return Image.getInstance(t);
        } catch (IOException e) {
            throw new DocumentException(e);
        }
    }

    /** 2026-03-09 becomes 03-09; names are cut to what fits under their column. */
    static String shorten(String label, float room) {
        String s = label == null ? "" : label;
        if (s.matches("\\d{4}-\\d{2}-\\d{2}")) {
            s = s.substring(5);
        }
        int max = Math.max(4, (int) (room / 3.6f));
        return s.length() > max ? s.substring(0, max - 1) + "." : s;
    }
}
