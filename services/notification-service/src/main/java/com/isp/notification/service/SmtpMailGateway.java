package com.isp.notification.service;

import com.isp.notification.config.NotificationProperties;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class SmtpMailGateway implements MailGateway {

    private final JavaMailSender sender;
    private final NotificationProperties props;

    public SmtpMailGateway(JavaMailSender sender, NotificationProperties props) {
        this.sender = sender;
        this.props = props;
    }

    @Override
    public void send(Mail mail) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            h.setFrom(new InternetAddress(props.getMail().getFrom(), props.getMail().getFromName(), "UTF-8"));
            h.setTo(mail.toName() == null || mail.toName().isBlank() ? new InternetAddress(mail.toEmail())
                    : new InternetAddress(mail.toEmail(), mail.toName(), "UTF-8"));
            h.setSubject(mail.subject());
            h.setText(mail.text(), mail.html());
            for (File f : mail.attachments()) {
                h.addAttachment(f.filename(), new ByteArrayResource(f.content()), f.contentType());
            }
            sender.send(message);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Email could not be built or sent: " + e.getMessage(), e);
        }
    }
}
