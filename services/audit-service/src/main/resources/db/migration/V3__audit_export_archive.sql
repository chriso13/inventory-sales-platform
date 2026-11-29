-- Phase 4: settings, nightly verification history, saved export reports and their runs, monthly archives.
-- None of this touches audit_records: the trail itself is still only ever inserted.

CREATE TABLE audit_settings (
    id                   INT         PRIMARY KEY CHECK (id = 1),
    archive_after_months INT         NOT NULL DEFAULT 12 CHECK (archive_after_months BETWEEN 0 AND 120),  -- 0 = no automatic archive
    nightly_verify       BOOLEAN     NOT NULL DEFAULT TRUE,
    last_archive_at      TIMESTAMPTZ
);
INSERT INTO audit_settings (id) VALUES (1);

CREATE TABLE audit_verification_runs (
    id                BIGSERIAL   PRIMARY KEY,
    run_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    kind              TEXT        NOT NULL,          -- SCHEDULED, MANUAL
    run_by            TEXT,
    ok                BOOLEAN     NOT NULL,
    checked           BIGINT      NOT NULL,
    first_broken_seq  BIGINT,
    problems          TEXT,
    duration_ms       BIGINT      NOT NULL
);
CREATE INDEX idx_audit_verification_runs ON audit_verification_runs (run_at DESC);

-- A saved export that runs on a schedule. It remembers what its creator was allowed to see (levels, branch) and
-- never shows more than that, whoever opens it later.
CREATE TABLE audit_report_defs (
    id              BIGSERIAL   PRIMARY KEY,
    name            TEXT        NOT NULL,
    frequency       TEXT        NOT NULL,            -- DAILY, WEEKLY, MONTHLY
    format          TEXT        NOT NULL,            -- XLSX, PDF, CSV
    module          TEXT,
    action          TEXT,
    outcome         TEXT,
    sensitivity     TEXT,
    q               TEXT,
    levels          TEXT        NOT NULL,            -- comma separated sensitivity levels of the creator
    branch_id       UUID,
    created_by_id   TEXT,
    created_by_name TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    active          BOOLEAN     NOT NULL DEFAULT TRUE,
    last_run_at     TIMESTAMPTZ
);

CREATE TABLE audit_report_runs (
    id           BIGSERIAL   PRIMARY KEY,
    def_id       BIGINT      NOT NULL REFERENCES audit_report_defs (id) ON DELETE CASCADE,
    run_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    kind         TEXT        NOT NULL,               -- SCHEDULED, MANUAL
    period_from  TIMESTAMPTZ NOT NULL,
    period_to    TIMESTAMPTZ NOT NULL,
    status       TEXT        NOT NULL,               -- OK, FAILED
    row_count    INT         NOT NULL DEFAULT 0,
    truncated    BOOLEAN     NOT NULL DEFAULT FALSE,
    file_name    TEXT,
    content_type TEXT,
    size_bytes   BIGINT      NOT NULL DEFAULT 0,
    content      BYTEA,
    error        TEXT
);
CREATE INDEX idx_audit_report_runs ON audit_report_runs (def_id, run_at DESC);
CREATE UNIQUE INDEX uq_audit_report_runs_period ON audit_report_runs (def_id, period_from) WHERE kind = 'SCHEDULED';

-- One sealed copy per calendar month of old lines: gzip JSON lines with the hash of every line, plus the SHA-256
-- of the file. The lines themselves stay in audit_records; nothing is deleted.
CREATE TABLE audit_archives (
    id              BIGSERIAL   PRIMARY KEY,
    month           TEXT        NOT NULL UNIQUE,     -- YYYY-MM (UTC, by when the line was recorded)
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by      TEXT,
    first_seq       BIGINT      NOT NULL,
    last_seq        BIGINT      NOT NULL,
    row_count       BIGINT      NOT NULL,
    first_prev_hash CHAR(64)    NOT NULL,
    last_hash       CHAR(64)    NOT NULL,
    sha256          CHAR(64)    NOT NULL,
    size_bytes      BIGINT      NOT NULL,
    content         BYTEA       NOT NULL
);
