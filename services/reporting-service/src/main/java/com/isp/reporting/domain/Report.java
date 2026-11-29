package com.isp.reporting.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "reports")
@Getter
@Setter
@NoArgsConstructor
public class Report {
    @Id
    private UUID id = UUID.randomUUID();
    @Enumerated(EnumType.STRING)
    private ReportType type;
    private LocalDate periodStart;
    private LocalDate periodEnd;
    @Enumerated(EnumType.STRING)
    private ReportStatus status = ReportStatus.GENERATING;
    @Enumerated(EnumType.STRING)
    private ReportOrigin origin;
    private String language = "en";
    private String title;
    private String requestedBy;
    private UUID headerId;
    private String headerName;
    /** null = the whole business. */
    private UUID branchId;
    private String branchName;
    /** The currency the amounts are in. */
    private String currency = "USD";
    private String summary;
    private String error;
    private Instant createdAt = Instant.now();
    private Instant generatedAt;
    private Instant notifiedAt;
}
