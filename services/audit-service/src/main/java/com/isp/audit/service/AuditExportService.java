package com.isp.audit.service;

import com.isp.audit.service.AuditQueryService.Filter;
import com.isp.audit.web.Dtos.RecordDto;
import com.isp.common.web.BusinessException;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Turns a search into a file (Excel, PDF or CSV). Only what the caller may see ever reaches the file. */
@Service
public class AuditExportService {

    public static final int MAX_ROWS = 20_000;
    public static final int MAX_PDF_ROWS = 2_000;

    public record Output(byte[] bytes, String contentType, String fileName, int rows, boolean truncated) { }

    private static final String[] HEAD = {"Seq", "Time", "Module", "Action", "Record type", "Record", "Outcome",
            "Level", "Done by", "Branch", "IP address", "What happened", "Reason", "Operation", "Hash"};
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");

    private final AuditQueryService query;

    public AuditExportService(AuditQueryService query) {
        this.query = query;
    }

    public Output build(Filter f, AuditAccess access, String format, ZoneId zone, String title) {
        String fmt = format == null ? "XLSX" : format.trim().toUpperCase(Locale.ROOT);
        int cap = "PDF".equals(fmt) ? MAX_PDF_ROWS : MAX_ROWS;
        List<RecordDto> found = query.export(f, access, cap + 1);
        boolean truncated = found.size() > cap;
        List<RecordDto> rows = truncated ? found.subList(0, cap) : found;
        String stamp = ZonedDateTime.now(zone).format(STAMP);
        try {
            return switch (fmt) {
                case "XLSX" -> new Output(xlsx(rows, zone), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "audit-trail-" + stamp + ".xlsx", rows.size(), truncated);
                case "CSV" -> new Output(csv(rows, zone), "text/csv; charset=utf-8", "audit-trail-" + stamp + ".csv",
                        rows.size(), truncated);
                case "PDF" -> new Output(pdf(rows, zone, title, f, truncated, access), "application/pdf",
                        "audit-trail-" + stamp + ".pdf", rows.size(), truncated);
                default -> throw new BusinessException(HttpStatus.BAD_REQUEST, "error.validation");
            };
        } catch (IOException | DocumentException e) {
            throw new IllegalStateException("Could not build the audit export", e);
        }
    }

    private static String[] cells(RecordDto r, ZoneId zone) {
        return new String[]{String.valueOf(r.seq()), TIME.format(r.occurredAt().atZone(zone)), r.module(), r.action(),
                r.entityType(), r.entityLabel() != null ? r.entityLabel() : r.entityId(), r.outcome(), r.sensitivity(),
                r.actorName(), r.branchId() == null ? null : r.branchId().toString(), r.ipAddress(), r.summary(),
                r.reason(), r.correlationId(), r.hash()};
    }

    // ------------------------------------------------------------------ Excel
    private byte[] xlsx(List<RecordDto> rows, ZoneId zone) throws IOException {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(100); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Audit trail");
            CellStyle head = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font bold = wb.createFont();
            bold.setBold(true);
            bold.setColor(IndexedColors.WHITE.getIndex());
            head.setFont(bold);
            head.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Row h = sheet.createRow(0);
            for (int i = 0; i < HEAD.length; i++) {
                h.createCell(i).setCellValue(HEAD[i]);
                h.getCell(i).setCellStyle(head);
            }
            int[] widths = {8, 19, 12, 22, 16, 28, 10, 11, 20, 36, 15, 60, 30, 36, 66};
            for (int i = 0; i < widths.length; i++) {
                sheet.setColumnWidth(i, widths[i] * 256);
            }
            int n = 1;
            for (RecordDto r : rows) {
                Row row = sheet.createRow(n++);
                String[] c = cells(r, zone);
                row.createCell(0).setCellValue(r.seq());
                for (int i = 1; i < c.length; i++) {
                    row.createCell(i).setCellValue(clip(c[i], 32000));
                }
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new CellRangeAddress(0, Math.max(rows.size(), 1), 0, HEAD.length - 1));
            wb.write(out);
            wb.dispose();
            return out.toByteArray();
        }
    }

    // ------------------------------------------------------------------ CSV (UTF-8 with a BOM so Excel reads accents)
    private byte[] csv(List<RecordDto> rows, ZoneId zone) {
        StringBuilder sb = new StringBuilder("﻿");
        sb.append(String.join(",", HEAD)).append("\r\n");
        for (RecordDto r : rows) {
            String[] c = cells(r, zone);
            for (int i = 0; i < c.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(csvCell(c[i]));
            }
            sb.append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Quotes the cell, and neutralises anything a spreadsheet would run as a formula. */
    static String csvCell(String v) {
        if (v == null) {
            return "";
        }
        String s = v;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) {
            s = "'" + s;
        }
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    // ------------------------------------------------------------------ PDF (landscape, the columns people read)
    private byte[] pdf(List<RecordDto> rows, ZoneId zone, String title, Filter f, boolean truncated, AuditAccess access)
            throws DocumentException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4.rotate(), 24, 24, 28, 28);
        PdfWriter.getInstance(doc, out);
        doc.open();
        Font h1 = new Font(Font.HELVETICA, 14, Font.BOLD, Color.BLACK);
        Font small = new Font(Font.HELVETICA, 8, Font.ITALIC, Color.GRAY);
        Font th = new Font(Font.HELVETICA, 8, Font.BOLD, Color.WHITE);
        Font td = new Font(Font.HELVETICA, 7.5f, Font.NORMAL, Color.BLACK);
        doc.add(new Paragraph(title == null || title.isBlank() ? "Audit trail" : title, h1));
        doc.add(new Paragraph(describe(f, zone) + " · " + rows.size() + " lines"
                + " · generated " + ZonedDateTime.now(zone).format(TIME) + (access.userName() == null ? "" : " by " + access.userName()), small));
        if (truncated) {
            doc.add(new Paragraph("Only the newest " + MAX_PDF_ROWS + " lines are shown. Narrow the search or use Excel for more.", small));
        }
        doc.add(new Paragraph(" "));
        String[] cols = {"Time", "Module", "Action", "Record", "Outcome", "Done by", "What happened"};
        PdfPTable t = new PdfPTable(new float[]{12, 8, 13, 17, 7, 12, 31});
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        for (String c : cols) {
            PdfPCell cell = new PdfPCell(new Phrase(c, th));
            cell.setBackgroundColor(new Color(0x1F, 0x3A, 0x5F));
            cell.setPadding(4);
            t.addCell(cell);
        }
        boolean band = false;
        for (RecordDto r : rows) {
            String[] c = {TIME.format(r.occurredAt().atZone(zone)), r.module(), r.action(),
                    r.entityLabel() != null ? r.entityLabel() : r.entityId(), r.outcome(), r.actorName(), r.summary()};
            for (String v : c) {
                PdfPCell cell = new PdfPCell(new Phrase(clip(v == null ? "" : v, 400), td));
                cell.setPadding(3);
                cell.setHorizontalAlignment(Element.ALIGN_LEFT);
                if (band) {
                    cell.setBackgroundColor(new Color(0xF2, 0xF5, 0xF9));
                }
                t.addCell(cell);
            }
            band = !band;
        }
        doc.add(t);
        doc.close();
        return out.toByteArray();
    }

    private static String describe(Filter f, ZoneId zone) {
        StringBuilder sb = new StringBuilder();
        if (f.from() != null) {
            sb.append("from ").append(TIME.format(f.from().atZone(zone))).append(' ');
        }
        if (f.to() != null) {
            sb.append("to ").append(TIME.format(f.to().atZone(zone))).append(' ');
        }
        add(sb, "area", f.module());
        add(sb, "action", f.action());
        add(sb, "outcome", f.outcome());
        add(sb, "level", f.sensitivity());
        add(sb, "search", f.q());
        return sb.length() == 0 ? "all lines" : sb.toString().trim();
    }

    private static void add(StringBuilder sb, String k, String v) {
        if (v != null && !v.isBlank()) {
            sb.append(k).append(' ').append(v).append(' ');
        }
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
