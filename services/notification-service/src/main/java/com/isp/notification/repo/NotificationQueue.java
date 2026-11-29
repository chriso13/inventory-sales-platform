package com.isp.notification.repo;

import com.isp.notification.domain.Draft;
import com.isp.notification.domain.Notification;
import com.isp.notification.domain.NotificationStatus;
import com.isp.notification.domain.NotificationType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.LinkedHashMap;

/** The email queue, stored in the notifications table. Several service instances can share it safely. */
@Repository
public class NotificationQueue {

    private static final RowMapper<Notification> MAPPER = NotificationQueue::map;

    private final JdbcTemplate jdbc;

    public NotificationQueue(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if queued, false if the same email about the same thing already exists. */
    public boolean enqueue(Draft d) {
        return jdbc.update("""
                insert into notifications (id, type, recipient_email, recipient_name, language, subject, body_html,
                                           body_text, attachments, related_id, status)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING') on conflict do nothing
                """, UUID.randomUUID(), d.type().name(), d.recipientEmail(), d.recipientName(), d.language(),
                d.subject(), d.html(), d.text(), d.attachments(), d.relatedId()) == 1;
    }

    /**
     * Takes up to {@code limit} emails that are due. Each one is marked SENDING, its attempt counter goes up and
     * it becomes due again after {@code claimMinutes}, so an email whose sender crashed is not lost.
     * FOR UPDATE SKIP LOCKED lets several instances work in parallel without taking the same email.
     */
    public List<Notification> claim(int limit, int claimMinutes) {
        List<UUID> ids = jdbc.queryForList("""
                update notifications set status = 'SENDING', attempts = attempts + 1,
                       next_attempt_at = now() + make_interval(mins => ?)
                where id in (select id from notifications
                             where status in ('PENDING','SENDING') and next_attempt_at <= now()
                             order by next_attempt_at limit ? for update skip locked)
                returning id
                """, UUID.class, claimMinutes, limit);
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Notification> result = new ArrayList<>();
        for (UUID id : ids) {
            find(id).ifPresent(result::add);
        }
        result.sort(java.util.Comparator.comparing(Notification::createdAt));
        return result;
    }

    public void markSent(UUID id) {
        jdbc.update("update notifications set status = 'SENT', sent_at = now(), last_error = null where id = ?", id);
    }

    /** Back to the queue, to be tried again at {@code next}. */
    public void reschedule(UUID id, Instant next, String error) {
        jdbc.update("update notifications set status = 'PENDING', next_attempt_at = ?, last_error = ? where id = ?",
                Timestamp.from(next), trim(error), id);
    }

    public void markFailed(UUID id, String error) {
        jdbc.update("update notifications set status = 'FAILED', last_error = ? where id = ?", trim(error), id);
    }

    /** FAILED -> PENDING with a fresh attempt counter. @return false if it was not FAILED. */
    public boolean retry(UUID id) {
        return jdbc.update("""
                update notifications set status = 'PENDING', attempts = 0, next_attempt_at = now(), last_error = null
                where id = ? and status = 'FAILED'""", id) == 1;
    }

    public Optional<Notification> find(UUID id) {
        return jdbc.query("select * from notifications where id = ?", MAPPER, id).stream().findFirst();
    }

    public List<Notification> list(NotificationStatus status, NotificationType type, int limit, long offset) {
        return jdbc.query("""
                select * from notifications where (?::text is null or status = ?) and (?::text is null or type = ?)
                order by created_at desc, id limit ? offset ?
                """, MAPPER, name(status), name(status), name(type), name(type), limit, offset);
    }

    public long count(NotificationStatus status, NotificationType type) {
        Long n = jdbc.queryForObject("""
                select count(*) from notifications where (?::text is null or status = ?) and (?::text is null or type = ?)
                """, Long.class, name(status), name(status), name(type), name(type));
        return n == null ? 0 : n;
    }

    /** Number of emails per status (every status is present, also with 0). */
    public Map<String, Long> countsByStatus() {
        Map<String, Long> m = new LinkedHashMap<>();
        for (NotificationStatus s : NotificationStatus.values()) {
            m.put(s.name(), 0L);
        }
        jdbc.query("select status, count(*) from notifications group by status",
                rs -> { m.put(rs.getString(1), rs.getLong(2)); });
        return m;
    }

    private static String name(Enum<?> e) {
        return e == null ? null : e.name();
    }

    private static String trim(String s) {
        return s == null ? null : (s.length() > 480 ? s.substring(0, 480) : s);
    }

    private static Notification map(ResultSet rs, int row) throws SQLException {
        return new Notification(rs.getObject("id", UUID.class), NotificationType.valueOf(rs.getString("type")),
                rs.getString("recipient_email"), rs.getString("recipient_name"), rs.getString("language"),
                rs.getString("subject"), rs.getString("body_html"), rs.getString("body_text"),
                rs.getString("attachments"), rs.getString("related_id"), NotificationStatus.valueOf(rs.getString("status")),
                rs.getInt("attempts"), rs.getString("last_error"), instant(rs, "created_at"),
                instant(rs, "next_attempt_at"), instant(rs, "sent_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }
}
