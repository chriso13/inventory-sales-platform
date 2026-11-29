package com.isp.audit.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Who read the audit trail. A problem here never blocks the read itself. */
@Service
public class AccessLog {

    private static final Logger log = LoggerFactory.getLogger(AccessLog.class);
    private final JdbcTemplate jdbc;

    public AccessLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void log(String userId, String userName, String action, String detail) {
        try {
            jdbc.update("insert into audit_access_log (user_id, user_name, action, detail) values (?,?,?,?)",
                    userId, userName, action, detail);
        } catch (RuntimeException e) {
            log.warn("Access log write failed", e);
        }
    }
}
