package com.isp.audit.service;

import com.isp.common.web.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;

/** The few switches of the audit module. Nothing here can delete or change an audit line. */
@Service
public class AuditSettingsService {

    public record Settings(int archiveAfterMonths, boolean nightlyVerify, Instant lastArchiveAt) { }

    private final JdbcTemplate jdbc;

    public AuditSettingsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Settings get() {
        return jdbc.queryForObject("select archive_after_months, nightly_verify, last_archive_at from audit_settings where id = 1",
                (rs, i) -> new Settings(rs.getInt(1), rs.getBoolean(2),
                        rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant()));
    }

    @Transactional
    public Settings update(int archiveAfterMonths, boolean nightlyVerify) {
        if (archiveAfterMonths < 0 || archiveAfterMonths > 120) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.validation");
        }
        jdbc.update("update audit_settings set archive_after_months = ?, nightly_verify = ? where id = 1",
                archiveAfterMonths, nightlyVerify);
        return get();
    }

    @Transactional
    public void archiveRan(Instant at) {
        jdbc.update("update audit_settings set last_archive_at = ? where id = 1", Timestamp.from(at));
    }
}
