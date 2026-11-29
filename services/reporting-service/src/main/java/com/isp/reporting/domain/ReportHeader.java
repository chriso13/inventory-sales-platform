package com.isp.reporting.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** A named header (company block and footer text) that can be chosen when a report is generated. */
@Entity
@Table(name = "report_headers")
@Getter
@Setter
@NoArgsConstructor
public class ReportHeader {
    @Id
    private UUID id = UUID.randomUUID();
    private String name;
    private String companyName;
    private String tagline;
    private String address;
    private String contact;
    private String footerText;
    private String accentColor = "#1F3A5F";
    @Column(name = "is_default")
    private boolean defaultHeader;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
}
