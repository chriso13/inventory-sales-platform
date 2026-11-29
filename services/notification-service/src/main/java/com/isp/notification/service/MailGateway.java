package com.isp.notification.service;

import java.util.List;

/** The way out to the mail server. A separate interface so the sending logic can be tested without SMTP. */
public interface MailGateway {

    record File(String filename, String contentType, byte[] content) { }

    record Mail(String toEmail, String toName, String subject, String html, String text, List<File> attachments) { }

    /** @throws RuntimeException when the mail server did not accept the message. */
    void send(Mail mail);
}
