CREATE SEQUENCE customer_number_seq START 1;

CREATE TABLE customers (
    id               UUID          PRIMARY KEY,
    customer_number  VARCHAR(20)   NOT NULL UNIQUE,
    type             VARCHAR(12)   NOT NULL CHECK (type IN ('INDIVIDUAL','BUSINESS')),
    first_name       VARCHAR(80),
    last_name        VARCHAR(80),
    company_name     VARCHAR(160),
    email            VARCHAR(160),
    phone            VARCHAR(40),
    address_line     VARCHAR(200),
    city             VARCHAR(80),
    state            VARCHAR(80),
    postal_code      VARCHAR(20),
    country          VARCHAR(80),
    notes            VARCHAR(500),
    active           BOOLEAN       NOT NULL DEFAULT TRUE,
    total_spent      NUMERIC(14,2) NOT NULL DEFAULT 0,
    order_count      INT           NOT NULL DEFAULT 0,
    last_purchase_at TIMESTAMPTZ,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version          BIGINT        NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_customer_email ON customers (lower(email)) WHERE email IS NOT NULL;
CREATE INDEX idx_customer_last_name ON customers (lower(last_name));
CREATE INDEX idx_customer_company   ON customers (lower(company_name));
CREATE INDEX idx_customer_phone     ON customers (phone);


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
