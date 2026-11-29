-- One row per email to send. The row is the queue: a scheduler sends PENDING rows and retries failures with a back-off.
CREATE TABLE notifications (
    id              UUID         PRIMARY KEY,
    type            VARCHAR(12)  NOT NULL CHECK (type IN ('REPORT','LOW_STOCK','RECEIPT','REFUND','TEST')),
    channel         VARCHAR(8)   NOT NULL DEFAULT 'EMAIL',
    recipient_email VARCHAR(160) NOT NULL,
    recipient_name  VARCHAR(120),
    language        VARCHAR(5)   NOT NULL DEFAULT 'en',
    subject         VARCHAR(300) NOT NULL,
    body_html       TEXT         NOT NULL,
    body_text       TEXT         NOT NULL,
    attachments     TEXT,                        -- JSON list of {filename, contentType, url}, downloaded when sending
    related_id      VARCHAR(80),                 -- report id, sale id, return id ... (what the email is about)
    status          VARCHAR(10)  NOT NULL CHECK (status IN ('PENDING','SENDING','SENT','FAILED')),
    attempts        INT          NOT NULL DEFAULT 0,
    last_error      VARCHAR(500),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    next_attempt_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    sent_at         TIMESTAMPTZ
);
CREATE INDEX idx_notifications_due ON notifications (next_attempt_at) WHERE status IN ('PENDING','SENDING');
CREATE INDEX idx_notifications_created ON notifications (created_at DESC);
-- the same email about the same thing is never queued twice (events can be delivered more than once)
CREATE UNIQUE INDEX uq_notification_once ON notifications (type, related_id, lower(recipient_email))
    WHERE related_id IS NOT NULL;

-- Read models filled from events: who are the customers, and which customer bought in which sale
CREATE TABLE customer_contacts (
    customer_id UUID         PRIMARY KEY,
    name        VARCHAR(160) NOT NULL,
    email       VARCHAR(160),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE TABLE sale_customers (
    sale_id     UUID         PRIMARY KEY,
    customer_id UUID         NOT NULL,
    sale_number VARCHAR(24)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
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
