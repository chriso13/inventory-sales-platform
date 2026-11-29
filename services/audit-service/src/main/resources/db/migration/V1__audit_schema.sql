-- The audit trail. Rows are only ever inserted: triggers refuse UPDATE, DELETE and TRUNCATE, and every row
-- carries the hash of the row before it (a chain), so an edit or a removal anywhere breaks verification.
-- Text columns hold exactly what was hashed (JSON is stored as the canonical text that was hashed).
CREATE TABLE audit_records (
    seq           BIGSERIAL    PRIMARY KEY,
    event_id      UUID         NOT NULL UNIQUE,
    occurred_at   TIMESTAMPTZ  NOT NULL,
    recorded_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    service       TEXT,
    module        TEXT         NOT NULL,
    action        TEXT         NOT NULL,
    entity_type   TEXT,
    entity_id     TEXT,
    entity_label  TEXT,
    outcome       TEXT         NOT NULL,
    sensitivity   TEXT         NOT NULL,
    actor_user_id TEXT,
    actor_name    TEXT,
    branch_id     UUID,
    ip_address    TEXT,
    correlation_id TEXT,
    caused_by     UUID,
    reason        TEXT,
    summary       TEXT,
    before_json   TEXT,
    after_json    TEXT,
    metadata_json TEXT,
    prev_hash     CHAR(64)     NOT NULL,
    hash          CHAR(64)     NOT NULL
);
CREATE INDEX idx_audit_time        ON audit_records (occurred_at DESC, seq DESC);
CREATE INDEX idx_audit_module      ON audit_records (module, action);
CREATE INDEX idx_audit_entity      ON audit_records (entity_type, entity_id);
CREATE INDEX idx_audit_actor       ON audit_records (actor_user_id);
CREATE INDEX idx_audit_branch      ON audit_records (branch_id);
CREATE INDEX idx_audit_correlation ON audit_records (correlation_id) WHERE correlation_id IS NOT NULL;
CREATE INDEX idx_audit_caused_by   ON audit_records (caused_by) WHERE caused_by IS NOT NULL;

-- Messages that could not be turned into an audit line are kept here, never dropped.
CREATE TABLE audit_quarantine (
    id          BIGSERIAL    PRIMARY KEY,
    received_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    raw_message TEXT         NOT NULL,
    error       TEXT         NOT NULL
);

-- Signed seals of the chain (also copied outside the database), so a rewrite of the whole chain is detected too.
CREATE TABLE audit_checkpoints (
    id           BIGSERIAL    PRIMARY KEY,
    taken_at     TIMESTAMPTZ  NOT NULL,
    last_seq     BIGINT       NOT NULL,
    last_hash    CHAR(64)     NOT NULL,
    record_count BIGINT       NOT NULL,
    kind         TEXT         NOT NULL,
    taken_by     TEXT,
    signature    CHAR(64)     NOT NULL
);

-- Who looked at the audit trail.
CREATE TABLE audit_access_log (
    id        BIGSERIAL    PRIMARY KEY,
    at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    user_id   TEXT,
    user_name TEXT,
    action    TEXT         NOT NULL,
    detail    TEXT
);

CREATE FUNCTION audit_refuse_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'The audit trail is append-only: % on % is not allowed', TG_OP, TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_records_append_only BEFORE UPDATE OR DELETE ON audit_records
    FOR EACH ROW EXECUTE FUNCTION audit_refuse_change();
CREATE TRIGGER audit_records_no_truncate BEFORE TRUNCATE ON audit_records
    FOR EACH STATEMENT EXECUTE FUNCTION audit_refuse_change();
CREATE TRIGGER audit_checkpoints_append_only BEFORE UPDATE OR DELETE ON audit_checkpoints
    FOR EACH ROW EXECUTE FUNCTION audit_refuse_change();
CREATE TRIGGER audit_access_log_append_only BEFORE UPDATE OR DELETE ON audit_access_log
    FOR EACH ROW EXECUTE FUNCTION audit_refuse_change();
