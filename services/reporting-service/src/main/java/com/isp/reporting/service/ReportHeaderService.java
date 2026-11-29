package com.isp.reporting.service;

import com.isp.common.web.BusinessException;
import com.isp.reporting.domain.ReportHeader;
import com.isp.reporting.repo.ReportHeaderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Add, change, delete and find the report headers. At most one header is the default. */
@Service
public class ReportHeaderService {

    private final ReportHeaderRepository repo;

    public ReportHeaderService(ReportHeaderRepository repo) {
        this.repo = repo;
    }

    @Transactional(readOnly = true)
    public List<ReportHeader> list() {
        return repo.findAllByOrderByNameAsc();
    }

    @Transactional
    public ReportHeader create(ReportHeader h) {
        if (repo.existsByNameIgnoreCase(h.getName())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.header_name_taken");
        }
        clean(h);
        h.setCreatedAt(Instant.now());
        h.setUpdatedAt(Instant.now());
        if (h.isDefaultHeader()) {
            repo.clearDefaultExcept(h.getId());   // first, so the "one default" unique index is never violated
        }
        return repo.saveAndFlush(h);
    }

    @Transactional
    public ReportHeader update(UUID id, ReportHeader in) {
        ReportHeader h = find(id);
        if (repo.existsByNameIgnoreCaseAndIdNot(in.getName(), id)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.header_name_taken");
        }
        if (in.isDefaultHeader()) {
            repo.clearDefaultExcept(id);          // before changing h: the query would flush a second default
        }
        h.setName(in.getName());
        h.setCompanyName(in.getCompanyName());
        h.setTagline(in.getTagline());
        h.setAddress(in.getAddress());
        h.setContact(in.getContact());
        h.setFooterText(in.getFooterText());
        h.setAccentColor(in.getAccentColor());
        h.setDefaultHeader(in.isDefaultHeader());
        clean(h);
        h.setUpdatedAt(Instant.now());
        return repo.saveAndFlush(h);
    }

    @Transactional
    public void delete(UUID id) {
        repo.delete(find(id));
    }

    /**
     * The header for a report: the chosen one, or the default when none is chosen. Returns null when the user
     * chose nothing and no default exists (the report then has no header block, as before).
     */
    @Transactional(readOnly = true)
    public ReportHeader resolve(UUID chosen) {
        if (chosen != null) {
            return find(chosen);
        }
        return repo.findByDefaultHeaderTrue().orElse(null);
    }

    private ReportHeader find(UUID id) {
        return repo.findById(id).orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.header_not_found"));
    }

    private static void clean(ReportHeader h) {
        h.setName(h.getName().trim());
        h.setCompanyName(h.getCompanyName().trim());
        h.setTagline(blankToNull(h.getTagline()));
        h.setAddress(blankToNull(h.getAddress()));
        h.setContact(blankToNull(h.getContact()));
        h.setFooterText(blankToNull(h.getFooterText()));
        h.setAccentColor(h.getAccentColor() == null ? "#1F3A5F" : h.getAccentColor().toUpperCase());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
