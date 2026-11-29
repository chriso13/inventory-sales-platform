package com.isp.credit.service;

import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditPurchase;
import com.isp.credit.domain.CreditSettings;
import com.isp.credit.domain.CreditStatus;
import com.isp.credit.repo.CreditAccountRepository;
import com.isp.credit.repo.CreditPurchaseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * Payment reminders. Every morning each unpaid purchase that is due within the configured number of days (or is
 * already overdue) produces one credit.payment.reminder event, and again every 7 days while it stays unpaid.
 */
@Service
public class CreditReminderService {

    private static final Logger log = LoggerFactory.getLogger(CreditReminderService.class);

    private final CreditPurchaseRepository purchases;
    private final CreditAccountRepository accounts;
    private final CreditSettingsService settings;
    private final CreditEvents events;
    private final Clock clock;

    public CreditReminderService(CreditPurchaseRepository purchases, CreditAccountRepository accounts,
                                 CreditSettingsService settings, CreditEvents events, Clock clock) {
        this.purchases = purchases;
        this.accounts = accounts;
        this.settings = settings;
        this.events = events;
        this.clock = clock;
    }

    @Scheduled(cron = "${credit.reminders.cron:0 0 8 * * *}", zone = "${credit.timezone:America/New_York}")
    public void scheduled() {
        int n = sendReminders();
        if (n > 0) {
            log.info("{} credit payment reminder(s) published", n);
        }
    }

    /** @return how many reminders were published (also called by the "send reminders now" button). */
    @Transactional
    public int sendReminders() {
        CreditSettings s = settings.get();
        if (!s.isRemindersEnabled()) {
            return 0;
        }
        LocalDate today = LocalDate.now(clock);
        List<CreditPurchase> due = purchases.dueForReminder(today.plusDays(s.getReminderDaysBefore()),
                today.minusDays(7));
        int sent = 0;
        for (CreditPurchase p : due) {
            CreditAccount a = accounts.findById(p.getAccountId()).orElse(null);
            if (a == null || a.getStatus() == CreditStatus.CLOSED) {
                continue;
            }
            events.reminder(p, a, p.getDueDate().isBefore(today));
            p.setLastRemindedOn(today);
            sent++;
        }
        return sent;
    }
}
