package com.isp.notification.service;

import com.isp.messaging.Events;
import com.isp.messaging.events.Contracts.LowStockDetected;
import com.isp.messaging.events.Contracts.ReportFileInfo;
import com.isp.messaging.events.Contracts.ReportReady;
import com.isp.messaging.events.Contracts.SaleCompleted;
import com.isp.notification.config.NotificationProperties;
import com.isp.notification.domain.Draft;
import com.isp.notification.domain.NotificationType;
import com.isp.notification.service.EmailTemplates.Content;
import com.isp.notification.service.UserDirectory.UserContact;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Turns business events into email drafts (who gets what, in which language, with which attachments). */
@Component
public class NotificationFactory {

    /** A file that is downloaded when the email is sent. */
    public record Attachment(String filename, String contentType, String url) { }

    private final EmailTemplates templates;
    private final NotificationProperties props;

    public NotificationFactory(EmailTemplates templates, NotificationProperties props) {
        this.templates = templates;
        this.props = props;
    }

    public List<Draft> report(ReportReady r) {
        String attachments = json(r.files() == null ? List.<Attachment>of() : r.files().stream()
                .map(f -> attachment(r.reportId(), f)).toList());
        return r.recipients().stream().map(rec -> {
            String lang = lang(rec.language());
            Content c = templates.report(r, rec.name(), lang);
            return new Draft(NotificationType.REPORT, rec.email(), rec.name(), lang, c.subject(), c.html(), c.text(),
                    attachments, r.reportId().toString());
        }).toList();
    }

    public List<Draft> lowStock(LowStockDetected e, UUID eventId, List<UserContact> users) {
        return users.stream().filter(u -> u.email() != null && !u.email().isBlank()).map(u -> {
            String lang = lang(u.language());
            Content c = templates.lowStock(e, u.fullName() != null ? u.fullName() : u.username(), lang);
            return new Draft(NotificationType.LOW_STOCK, u.email(), u.fullName(), lang, c.subject(), c.html(),
                    c.text(), null, eventId.toString());
        }).toList();
    }

    public Draft receipt(SaleCompleted s, String name, String email) {
        String lang = lang(null);
        Content c = templates.receipt(s, name, lang);
        return new Draft(NotificationType.RECEIPT, email, name, lang, c.subject(), c.html(), c.text(), null,
                s.saleId().toString());
    }

    public Draft refund(UUID returnId, String saleNumber, BigDecimal amount, String name, String email) {
        String lang = lang(null);
        Content c = templates.refund(saleNumber, amount, name, lang);
        return new Draft(NotificationType.REFUND, email, name, lang, c.subject(), c.html(), c.text(), null,
                returnId.toString());
    }

    /** relatedId is null: a test email can be sent to the same address as often as wanted. */
    public Draft test(String email, String language) {
        String lang = lang(language);
        Content c = templates.test(lang);
        return new Draft(NotificationType.TEST, email, null, lang, c.subject(), c.html(), c.text(), null, null);
    }

    static Attachment attachment(UUID reportId, ReportFileInfo f) {
        boolean pdf = "PDF".equalsIgnoreCase(f.format());
        return new Attachment(f.filename(),
                pdf ? "application/pdf" : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "http://reporting-service/internal/reports/" + reportId + "/files/" + f.format().toLowerCase());
    }

    private String lang(String language) {
        String l = language == null || language.isBlank() ? props.getDefaultLanguage() : language;
        return "fr".equalsIgnoreCase(l) ? "fr" : "en";
    }

    private static String json(List<Attachment> list) {
        return list.isEmpty() ? null : Events.toJson(list);
    }

}
