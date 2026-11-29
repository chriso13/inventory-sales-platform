-- purchasing-service: suppliers (purchase orders and receipts follow in 14b).
CREATE TABLE suppliers (
    id                 UUID         PRIMARY KEY,
    name               VARCHAR(150) NOT NULL,
    contact_name       VARCHAR(120),
    email              VARCHAR(254),
    phone              VARCHAR(30),
    address            VARCHAR(300),
    tax_id             VARCHAR(40),
    currency           VARCHAR(3),
    payment_terms_days INT          NOT NULL DEFAULT 30 CHECK (payment_terms_days BETWEEN 0 AND 365),
    notes              VARCHAR(1000),
    active             BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_supplier_name ON suppliers (lower(name));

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
