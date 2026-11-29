-- branch-service: one business made of one or more branches, manual exchange rates.
CREATE TABLE business (
    id               SMALLINT     PRIMARY KEY CHECK (id = 1),          -- exactly one row
    name             VARCHAR(150) NOT NULL,
    mode             VARCHAR(10)  NOT NULL CHECK (mode IN ('RETAIL','WHOLESALE','MIXED')),
    multi_branch     BOOLEAN      NOT NULL DEFAULT FALSE,               -- FALSE = single shop: branch pickers stay hidden
    default_currency VARCHAR(3)      NOT NULL,
    updated_by       VARCHAR(64),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE branches (
    id         UUID         PRIMARY KEY,
    code       VARCHAR(20)  NOT NULL UNIQUE,
    name       VARCHAR(120) NOT NULL,
    address    VARCHAR(300),
    phone      VARCHAR(30),
    currency   VARCHAR(3)      NOT NULL,
    main       BOOLEAN      NOT NULL DEFAULT FALSE,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_one_main_branch ON branches (main) WHERE main;

CREATE TABLE exchange_rates (
    id             UUID          PRIMARY KEY,
    from_currency  VARCHAR(3)       NOT NULL,
    to_currency    VARCHAR(3)       NOT NULL CHECK (to_currency <> from_currency),
    rate           NUMERIC(18,8) NOT NULL CHECK (rate > 0),
    effective_date DATE          NOT NULL,
    created_by     VARCHAR(64),
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (from_currency, to_currency, effective_date)
);

-- Default: every business starts with a Main Branch with a FIXED id that other services use to backfill existing data.
INSERT INTO business (id, name, mode, multi_branch, default_currency) VALUES (1, 'My Business', 'RETAIL', FALSE, 'USD');
INSERT INTO branches (id, code, name, currency, main) VALUES ('00000000-0000-0000-0000-0000000000b1', 'MAIN', 'Main Branch', 'USD', TRUE);

-- Transactional outbox + idempotent inbox (same structure in every service using libs/messaging)
CREATE TABLE outbox_events (
    id           UUID         PRIMARY KEY,
    seq          BIGSERIAL    NOT NULL,
    topic        VARCHAR(100) NOT NULL,
    event_key    VARCHAR(100) NOT NULL,
    event_type   VARCHAR(100) NOT NULL,
    payload      TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    attempts     INT          NOT NULL DEFAULT 0,
    last_error   VARCHAR(500)
);
CREATE INDEX idx_outbox_pending ON outbox_events (seq) WHERE published_at IS NULL;

CREATE TABLE processed_events (
    event_id     UUID         NOT NULL,
    consumer     VARCHAR(100) NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (event_id, consumer)
);
