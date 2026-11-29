package com.isp.reporting.web;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Service-to-service only (X-Internal-Key): notification-service downloads the files to attach them to emails. */
@RestController
@RequestMapping("/internal/reports")
@Hidden
public class InternalReportController {

    private final FileResponder responder;

    InternalReportController(FileResponder responder) {
        this.responder = responder;
    }

    @GetMapping("/{id}/files/{format}")
    public ResponseEntity<byte[]> file(@PathVariable UUID id, @PathVariable String format) {
        return responder.respond(id, format);
    }
}
