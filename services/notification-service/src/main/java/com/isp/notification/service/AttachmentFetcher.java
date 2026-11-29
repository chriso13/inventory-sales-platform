package com.isp.notification.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.isp.messaging.Events;
import com.isp.notification.service.MailGateway.File;
import com.isp.notification.service.NotificationFactory.Attachment;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

/** Downloads the files of an email when it is sent (a report's PDF and Excel come from reporting-service). */
@Component
public class AttachmentFetcher {

    private final RestClient client;

    public AttachmentFetcher(RestClient internalRestClient) {
        this.client = internalRestClient;
    }

    /** @throws RuntimeException if a file cannot be downloaded: the email is then retried later. */
    public List<File> fetch(String attachmentsJson) {
        if (attachmentsJson == null || attachmentsJson.isBlank()) {
            return List.of();
        }
        List<Attachment> list;
        try {
            list = Events.MAPPER.readValue(attachmentsJson, new TypeReference<List<Attachment>>() { });
        } catch (Exception e) {
            throw new IllegalStateException("Attachment list is unreadable", e);
        }
        List<File> files = new ArrayList<>();
        for (Attachment a : list) {
            byte[] bytes = client.get().uri(a.url()).retrieve().body(byte[].class);
            if (bytes == null || bytes.length == 0) {
                throw new IllegalStateException("Attachment is empty: " + a.filename());
            }
            files.add(new File(a.filename(), a.contentType(), bytes));
        }
        return files;
    }
}
