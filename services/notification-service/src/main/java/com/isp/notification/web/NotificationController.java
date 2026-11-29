package com.isp.notification.web;

import com.isp.common.security.Permissions;
import com.isp.common.web.BusinessException;
import com.isp.notification.domain.Notification;
import com.isp.notification.domain.NotificationStatus;
import com.isp.notification.domain.NotificationType;
import com.isp.notification.repo.NotificationQueue;
import com.isp.notification.service.NotificationFactory;
import com.isp.notification.web.Dtos.NotificationDto;
import com.isp.notification.web.Dtos.TestEmailRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/** The email log: what was sent, what is waiting, what failed. Needs NOTIFICATION_MANAGE. */
@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications")
@PreAuthorize("hasAuthority('" + Permissions.NOTIFICATION_MANAGE + "')")
public class NotificationController {

    private final NotificationQueue queue;
    private final NotificationFactory factory;

    public NotificationController(NotificationQueue queue, NotificationFactory factory) {
        this.queue = queue;
        this.factory = factory;
    }

    @GetMapping
    @Operation(summary = "List emails, newest first")
    public Page<NotificationDto> list(@RequestParam(required = false) NotificationStatus status,
                                      @RequestParam(required = false) NotificationType type,
                                      @PageableDefault(size = 20) Pageable pageable) {
        var rows = queue.list(status, type, pageable.getPageSize(), pageable.getOffset()).stream()
                .map(n -> NotificationDto.from(n, false)).toList();
        return new PageImpl<>(rows, pageable, queue.count(status, type));
    }

    @GetMapping("/summary")
    @Operation(summary = "Number of emails per status")
    public Map<String, Long> summary() {
        return queue.countsByStatus();
    }

    @GetMapping("/{id}")
    public NotificationDto get(@PathVariable UUID id) {
        return NotificationDto.from(find(id), true);
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Send a FAILED email again")
    public NotificationDto retry(@PathVariable UUID id) {
        find(id);
        if (!queue.retry(id)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.notification_not_failed");
        }
        return NotificationDto.from(find(id), false);
    }

    @PostMapping("/test")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Queue a test email", description = "Check the list a few seconds later (or the Mailpit inbox).")
    public void test(@Valid @RequestBody TestEmailRequest request) {
        queue.enqueue(factory.test(request.email(), request.language()));
    }

    private Notification find(UUID id) {
        return queue.find(id).orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.notification_not_found"));
    }
}
