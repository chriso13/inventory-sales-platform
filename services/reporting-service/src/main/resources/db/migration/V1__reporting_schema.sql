-- Read model built from events of other services (sales, payments). Reports never query other databases.
CREATE TABLE sale_facts (
    sale_id      UUID          PRIMARY KEY,
    sale_number  VARCHAR(24)   NOT NULL,
    customer_id  UUID,
    cashier_id   VARCHAR(64),
    completed_at TIMESTAMPTZ   NOT NULL,
    subtotal     NUMERIC(14,2) NOT NULL,
    discount     NUMERIC(14,2) NOT NULL,
    tax          NUMERIC(14,2) NOT NULL,
    total        NUMERIC(14,2) NOT NULL,
    cogs         NUMERIC(14,2) NOT NULL          -- cost of goods sold (average cost at the time of sale)
);
CREATE INDEX idx_sale_facts_completed ON sale_facts (completed_at);

CREATE TABLE sale_line_facts (
    sale_id    UUID          NOT NULL REFERENCES sale_facts (sale_id) ON DELETE CASCADE,
    product_id UUID          NOT NULL,
    sku        VARCHAR(40)   NOT NULL,
    name       VARCHAR(200)  NOT NULL,
    quantity   INT           NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    unit_cost  NUMERIC(14,4) NOT NULL,
    PRIMARY KEY (sale_id, product_id)
);

CREATE TABLE return_facts (
    return_id      UUID          PRIMARY KEY,
    sale_id        UUID          NOT NULL,
    returned_at    TIMESTAMPTZ   NOT NULL,
    amount         NUMERIC(14,2) NOT NULL,         -- refunded to the customer (tax included)
    revenue_ex_tax NUMERIC(14,2) NOT NULL,
    cost           NUMERIC(14,2) NOT NULL          -- cost of the goods that came back
);
CREATE INDEX idx_return_facts_returned ON return_facts (returned_at);

CREATE TABLE return_line_facts (
    return_id  UUID          NOT NULL REFERENCES return_facts (return_id) ON DELETE CASCADE,
    product_id UUID          NOT NULL,
    sku        VARCHAR(40)   NOT NULL,
    name       VARCHAR(200)  NOT NULL,
    quantity   INT           NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    unit_cost  NUMERIC(14,4) NOT NULL,
    PRIMARY KEY (return_id, product_id)
);

CREATE TABLE payment_facts (
    payment_id  UUID          PRIMARY KEY,
    sale_id     UUID          NOT NULL,
    method      VARCHAR(12)   NOT NULL,
    amount      NUMERIC(14,2) NOT NULL,
    received_at TIMESTAMPTZ   NOT NULL
);
CREATE INDEX idx_payment_facts_received ON payment_facts (received_at);

-- Reports and their files
CREATE TABLE reports (
    id             UUID         PRIMARY KEY,
    type           VARCHAR(10)  NOT NULL CHECK (type IN ('WEEKLY','MONTHLY','ANNUAL','CUSTOM')),
    period_start   DATE         NOT NULL,
    period_end     DATE         NOT NULL,          -- inclusive
    status         VARCHAR(12)  NOT NULL CHECK (status IN ('GENERATING','READY','FAILED')),
    origin         VARCHAR(10)  NOT NULL CHECK (origin IN ('SCHEDULED','MANUAL')),
    language       VARCHAR(5)   NOT NULL,
    title          VARCHAR(200),
    requested_by   VARCHAR(64),
    summary        TEXT,                            -- key figures as JSON (shown in lists and emails)
    error          VARCHAR(500),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    generated_at   TIMESTAMPTZ,
    notified_at    TIMESTAMPTZ,                     -- when the "report ready" event for emailing was published
    CHECK (period_start <= period_end)
);
-- the automatic job can never create the same period twice, even with several instances running
CREATE UNIQUE INDEX uq_scheduled_report ON reports (type, period_start) WHERE origin = 'SCHEDULED';
CREATE INDEX idx_reports_created ON reports (created_at DESC);

CREATE TABLE report_files (
    report_id  UUID         NOT NULL REFERENCES reports (id) ON DELETE CASCADE,
    format     VARCHAR(4)   NOT NULL CHECK (format IN ('PDF','XLSX')),
    filename   VARCHAR(200) NOT NULL,
    content    BYTEA        NOT NULL,
    size_bytes BIGINT       NOT NULL,
    PRIMARY KEY (report_id, format)
);

-- People without an account (accountant, owner) who also get the scheduled reports
CREATE TABLE extra_recipients (
    id         UUID         PRIMARY KEY,
    email      VARCHAR(160) NOT NULL,
    name       VARCHAR(120) NOT NULL,
    language   VARCHAR(5)   NOT NULL DEFAULT 'en',
    weekly     BOOLEAN      NOT NULL DEFAULT TRUE,
    monthly    BOOLEAN      NOT NULL DEFAULT TRUE,
    annual     BOOLEAN      NOT NULL DEFAULT TRUE,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_extra_recipient_email ON extra_recipients (lower(email));

CREATE TABLE app_state (
    key   VARCHAR(60)  PRIMARY KEY,
    value VARCHAR(200) NOT NULL
);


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
