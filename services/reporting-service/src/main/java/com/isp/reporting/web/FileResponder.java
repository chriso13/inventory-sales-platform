package com.isp.reporting.web;

import com.isp.common.web.BusinessException;
import com.isp.reporting.repo.ReportFileStore;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Builds the download response of a stored report file (used by the public and the internal endpoint). */
@Component
class FileResponder {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ReportFileStore files;

    FileResponder(ReportFileStore files) {
        this.files = files;
    }

    ResponseEntity<byte[]> respond(UUID id, String format) {
        String f = switch (format.toLowerCase()) {
            case "pdf" -> "PDF";
            case "xlsx", "excel" -> "XLSX";
            default -> throw new BusinessException(HttpStatus.BAD_REQUEST, "error.report_format_unknown");
        };
        var file = files.find(id, f)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.report_not_found"));
        return ResponseEntity.ok()
                .contentType("PDF".equals(f) ? MediaType.APPLICATION_PDF : XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.filename(), StandardCharsets.UTF_8).build().toString())
                .contentLength(file.content().length)
                .body(file.content());
    }
}
