package com.isp.reporting.service;

import com.isp.common.web.BusinessException;
import com.isp.messaging.audit.AuditEvent;
import com.isp.reporting.audit.Auditor;
import com.isp.reporting.domain.ExtraRecipient;
import com.isp.reporting.domain.ReportType;
import com.isp.reporting.repo.ExtraRecipientRepository;
import com.isp.messaging.events.Contracts.ReportRecipient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Who gets the scheduled reports: every active user holding REPORT_RECEIVE_EMAIL (asked from user-service, so a
 * role change takes effect immediately), plus the extra recipients managed here. Duplicate emails are sent once.
 */
@Service
public class RecipientService {

    private static final Logger log = LoggerFactory.getLogger(RecipientService.class);

    record UserContact(UUID id, String username, String fullName, String email, String language) { }

    private final RestClient client;
    private final ExtraRecipientRepository extras;
    private final Auditor auditor;

    public RecipientService(RestClient internalRestClient, ExtraRecipientRepository extras, Auditor auditor) {
        this.auditor = auditor;
        this.client = internalRestClient;
        this.extras = extras;
    }

    /** @throws BusinessException 503 when user-service cannot be reached (the caller retries later). */
    @Transactional(readOnly = true)
    public List<ReportRecipient> resolve(ReportType type) {
        List<UserContact> users;
        try {
            users = client.get().uri("http://user-service/internal/users/with-permission/REPORT_RECEIVE_EMAIL")
                    .retrieve().body(new ParameterizedTypeReference<List<UserContact>>() { });
        } catch (Exception e) {
            log.warn("Could not load report recipients from user-service: {}", e.toString());
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "error.recipients_unavailable");
        }
        return merge(users == null ? List.of() : users, extras.findByActiveTrueOrderByName(), type);
    }

    static List<ReportRecipient> merge(List<UserContact> users, List<ExtraRecipient> extra, ReportType type) {
        Set<String> seen = new HashSet<>();
        List<ReportRecipient> result = new ArrayList<>();
        for (UserContact u : users) {
            if (u.email() != null && !u.email().isBlank() && seen.add(u.email().toLowerCase(Locale.ROOT))) {
                result.add(new ReportRecipient(u.id().toString(), u.fullName() != null ? u.fullName() : u.username(),
                        u.email(), u.language() == null ? "en" : u.language()));
            }
        }
        for (ExtraRecipient r : extra) {
            if (r.wants(type) && seen.add(r.getEmail().toLowerCase(Locale.ROOT))) {
                result.add(new ReportRecipient(null, r.getName(), r.getEmail(), r.getLanguage()));
            }
        }
        return result;
    }

    // ---- extra recipients (REPORT_MANAGE_RECIPIENTS)
    @Transactional(readOnly = true)
    public List<ExtraRecipient> listExtras() {
        return extras.findAllByOrderByName();
    }

    @Transactional
    public ExtraRecipient addExtra(ExtraRecipient r) {
        r.setEmail(r.getEmail().trim().toLowerCase(Locale.ROOT));
        if (extras.existsByEmailIgnoreCase(r.getEmail())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.recipient_email_taken");
        }
        ExtraRecipient saved = extras.save(r);
        audit("RECIPIENT_ADDED", saved, "Report recipient added", null, snap(saved));
        return saved;
    }

    @Transactional
    public ExtraRecipient updateExtra(UUID id, ExtraRecipient changes) {
        ExtraRecipient r = extras.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.recipient_not_found"));
        String email = changes.getEmail().trim().toLowerCase(Locale.ROOT);
        if (extras.existsByEmailIgnoreCaseAndIdNot(email, id)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.recipient_email_taken");
        }
        Map<String, Object> before = snap(r);
        r.setEmail(email);
        r.setName(changes.getName());
        r.setLanguage(changes.getLanguage());
        r.setWeekly(changes.isWeekly());
        r.setMonthly(changes.isMonthly());
        r.setAnnual(changes.isAnnual());
        r.setActive(changes.isActive());
        audit("RECIPIENT_CHANGED", r, "Report recipient changed", before, snap(r));
        return r;
    }

    @Transactional
    public void deleteExtra(UUID id) {
        ExtraRecipient r = extras.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.recipient_not_found"));
        Map<String, Object> before = snap(r);
        extras.deleteById(id);
        audit("RECIPIENT_REMOVED", r, "Report recipient removed", before, null);
    }

    /** The address is shortened so the audit trail does not become a second mailing list. */
    private static Map<String, Object> snap(ExtraRecipient r) {
        String e = r.getEmail();
        String shown = e == null || e.length() < 6 ? e : e.substring(0, 2) + "***" + e.substring(e.indexOf('@') < 0 ? e.length() - 2 : e.indexOf('@'));
        return Auditor.map("email", shown, "name", r.getName(), "weekly", r.isWeekly(), "monthly", r.isMonthly(),
                "annual", r.isAnnual(), "active", r.isActive());
    }

    private void audit(String action, ExtraRecipient r, String summary, Map<String, Object> before,
                       Map<String, Object> after) {
        auditor.save(auditor.line("REPORT", action).entity("REPORT_RECIPIENT", r.getId(), r.getName())
                .outcome(AuditEvent.SUCCESS).summary(summary).before(before).after(after));
    }
}
