package com.isp.reporting.web;

import com.fasterxml.jackson.core.type.TypeReference;
import com.isp.messaging.Events;
import com.isp.reporting.domain.ExtraRecipient;
import com.isp.reporting.domain.Report;
import com.isp.reporting.domain.ReportHeader;
import com.isp.reporting.domain.ReportOrigin;
import com.isp.reporting.domain.ReportStatus;
import com.isp.reporting.domain.ReportType;
import com.isp.reporting.repo.ReportFileStore.FileMeta;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    public record GenerateRequest(
            @NotNull ReportType type,
            /** CUSTOM only: first day, inclusive. */
            LocalDate startDate,
            /** CUSTOM only: last day, inclusive. */
            LocalDate endDate,
            /** WEEKLY / MONTHLY / ANNUAL: any day inside the wanted period. Empty = the last finished period. */
            LocalDate referenceDate,
            @Pattern(regexp = "en|fr", message = "must be en or fr") String language,
            /** Header template to print on the report. Empty = the default header (if one exists). */
            UUID headerId) { }

    public record HeaderRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 150) String companyName,
            @Size(max = 200) String tagline,
            @Size(max = 300) String address,
            @Size(max = 200) String contact,
            @Size(max = 300) String footerText,
            @NotBlank @Pattern(regexp = "#[0-9A-Fa-f]{6}", message = "must look like #1F3A5F") String accentColor,
            Boolean isDefault) {

        ReportHeader toEntity() {
            ReportHeader h = new ReportHeader();
            h.setName(name);
            h.setCompanyName(companyName);
            h.setTagline(tagline);
            h.setAddress(address);
            h.setContact(contact);
            h.setFooterText(footerText);
            h.setAccentColor(accentColor);
            h.setDefaultHeader(Boolean.TRUE.equals(isDefault));
            return h;
        }
    }

    public record HeaderDto(UUID id, String name, String companyName, String tagline, String address, String contact,
                            String footerText, String accentColor, boolean isDefault, Instant updatedAt) {
        static HeaderDto from(ReportHeader h) {
            return new HeaderDto(h.getId(), h.getName(), h.getCompanyName(), h.getTagline(), h.getAddress(),
                    h.getContact(), h.getFooterText(), h.getAccentColor(), h.isDefaultHeader(), h.getUpdatedAt());
        }
    }

    public record FileDto(String format, String filename, long sizeBytes) {
        static FileDto from(FileMeta m) {
            return new FileDto(m.format(), m.filename(), m.sizeBytes());
        }
    }

    public record ReportDto(UUID id, ReportType type, LocalDate periodStart, LocalDate periodEnd, ReportStatus status,
                            ReportOrigin origin, String language, String title, String headerName, UUID branchId, String branchName,
                            String currency, Map<String, String> summary,
                            String error, Instant createdAt, Instant generatedAt, Instant notifiedAt,
                            List<FileDto> files) {
        public static ReportDto from(Report r, List<FileMeta> files) {
            Map<String, String> summary = Map.of();
            if (r.getSummary() != null) {
                try {
                    summary = Events.MAPPER.readValue(r.getSummary(), new TypeReference<Map<String, String>>() { });
                } catch (Exception ignored) {
                    // a summary that cannot be read is simply not shown
                }
            }
            return new ReportDto(r.getId(), r.getType(), r.getPeriodStart(), r.getPeriodEnd(), r.getStatus(),
                    r.getOrigin(), r.getLanguage(), r.getTitle(), r.getHeaderName(), r.getBranchId(), r.getBranchName(),
                    r.getCurrency(), summary, r.getError(), r.getCreatedAt(),
                    r.getGeneratedAt(), r.getNotifiedAt(), files.stream().map(FileDto::from).toList());
        }
    }

    public record RecipientRequest(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 120) String name,
            @Pattern(regexp = "en|fr", message = "must be en or fr") String language,
            Boolean weekly, Boolean monthly, Boolean annual, Boolean active) {

        ExtraRecipient toEntity() {
            ExtraRecipient r = new ExtraRecipient();
            r.setEmail(email);
            r.setName(name);
            r.setLanguage(language == null ? "en" : language);
            r.setWeekly(weekly == null || weekly);
            r.setMonthly(monthly == null || monthly);
            r.setAnnual(annual == null || annual);
            r.setActive(active == null || active);
            return r;
        }
    }

    public record RecipientDto(UUID id, String email, String name, String language, boolean weekly, boolean monthly,
                               boolean annual, boolean active) {
        static RecipientDto from(ExtraRecipient r) {
            return new RecipientDto(r.getId(), r.getEmail(), r.getName(), r.getLanguage(), r.isWeekly(),
                    r.isMonthly(), r.isAnnual(), r.isActive());
        }
    }
}
