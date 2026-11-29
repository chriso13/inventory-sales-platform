package com.isp.credit.service;

import com.isp.credit.audit.Auditor;
import com.isp.credit.domain.CreditSettings;
import com.isp.credit.repo.CreditSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** Payment terms (days until a credit purchase is due) and reminder rules, chosen by the administrator. */
@Service
public class CreditSettingsService {

    private final CreditSettingsRepository repo;
    private final Auditor auditor;

    public CreditSettingsService(CreditSettingsRepository repo, Auditor auditor) {
        this.repo = repo;
        this.auditor = auditor;
    }

    @Transactional(readOnly = true)
    public CreditSettings get() {
        return repo.findById(1).orElseGet(CreditSettings::new);
    }

    @Transactional
    public CreditSettings update(int paymentTermDays, int reminderDaysBefore, boolean remindersEnabled, String by) {
        CreditSettings s = repo.findById(1).orElseGet(CreditSettings::new);
        var before = Auditor.map("paymentTermDays", s.getPaymentTermDays(), "reminderDaysBefore", s.getReminderDaysBefore(),
                "remindersEnabled", s.isRemindersEnabled());
        s.setPaymentTermDays(paymentTermDays);
        s.setReminderDaysBefore(reminderDaysBefore);
        s.setRemindersEnabled(remindersEnabled);
        s.setUpdatedAt(Instant.now());
        s.setUpdatedBy(by);
        auditor.save(auditor.line("CREDIT", "SETTINGS_CHANGED").entity("CREDIT_SETTINGS", 1, null)
                .summary("Credit payment terms and reminders changed").before(before)
                .after(Auditor.map("paymentTermDays", paymentTermDays, "reminderDaysBefore", reminderDaysBefore,
                        "remindersEnabled", remindersEnabled)));
        return repo.save(s);
    }
}
