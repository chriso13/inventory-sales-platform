-- Alerts raised from the audit trail (suspicious or costly things worth a person looking at). The audit lines
-- themselves stay untouched: an alert only points at them (first_seq / last_seq) and can be acknowledged.
CREATE TABLE audit_alerts (
    id            BIGSERIAL    PRIMARY KEY,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    rule          TEXT         NOT NULL,
    severity      TEXT         NOT NULL,            -- INFO, WARNING, CRITICAL
    sensitivity   TEXT         NOT NULL,            -- who may see it: the same levels as the audit lines
    title         TEXT         NOT NULL,
    detail        TEXT,
    actor_user_id TEXT,
    actor_name    TEXT,
    branch_id     UUID,
    first_seq     BIGINT,
    last_seq      BIGINT,
    occurrences   INT          NOT NULL DEFAULT 1,
    dedupe_key    TEXT         NOT NULL UNIQUE,     -- the same situation does not raise a second alert
    status        TEXT         NOT NULL DEFAULT 'OPEN',   -- OPEN, ACKNOWLEDGED
    ack_by        TEXT,
    ack_at        TIMESTAMPTZ,
    ack_note      TEXT
);
CREATE INDEX idx_audit_alerts_status ON audit_alerts (status, created_at DESC);

-- How far the alert scanner has read; it starts at the beginning so existing lines are checked once.
CREATE TABLE audit_alert_state (
    id       INT    PRIMARY KEY CHECK (id = 1),
    last_seq BIGINT NOT NULL
);
INSERT INTO audit_alert_state (id, last_seq) VALUES (1, 0);
