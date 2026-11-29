-- A sale_account is opened when sales-service says the stock is reserved and the customer owes `total`.
CREATE TABLE sale_accounts (
    sale_id     UUID          PRIMARY KEY,
    sale_number VARCHAR(24)   NOT NULL,
    customer_id UUID,
    total       NUMERIC(14,2) NOT NULL CHECK (total >= 0),
    state       VARCHAR(8)    NOT NULL CHECK (state IN ('OPEN','CLOSED')),
    notified    VARCHAR(20)   NOT NULL DEFAULT 'NONE' CHECK (notified IN ('NONE','AWAITING_CLEARANCE','COMPLETED')),
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- One row per tender: a split payment is several rows for the same sale.
CREATE TABLE payments (
    id              UUID          PRIMARY KEY,
    sale_id         UUID          NOT NULL REFERENCES sale_accounts (sale_id),
    method          VARCHAR(12)   NOT NULL CHECK (method IN ('CASH','CHECK','CREDIT_CARD','DEBIT_CARD')),
    status          VARCHAR(20)   NOT NULL CHECK (status IN ('PENDING','AWAITING_CLEARANCE','SUCCEEDED','FAILED',
                                  'CANCELLED','BOUNCED','PARTIALLY_REFUNDED','REFUNDED')),
    amount          NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    refunded_amount NUMERIC(14,2) NOT NULL DEFAULT 0,
    idempotency_key VARCHAR(100)  UNIQUE,
    cash_tendered   NUMERIC(14,2),
    cash_change     NUMERIC(14,2),
    check_number    VARCHAR(40),
    check_bank      VARCHAR(100),
    check_payer     VARCHAR(120),
    card_intent_id  VARCHAR(100)  UNIQUE,          -- Stripe PaymentIntent id (no card data is ever stored here)
    card_funding    VARCHAR(12),                   -- credit | debit | prepaid, as reported by the processor
    failure_reason  VARCHAR(500),
    created_by      VARCHAR(64),
    created_by_name VARCHAR(120),
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    completed_at    TIMESTAMPTZ
);
CREATE INDEX idx_payments_sale   ON payments (sale_id, created_at);
CREATE INDEX idx_payments_status ON payments (status, created_at DESC);
-- the same check (bank + number) cannot be accepted twice while it is still live
CREATE UNIQUE INDEX uq_live_check ON payments (lower(check_bank), check_number)
    WHERE method = 'CHECK' AND status IN ('AWAITING_CLEARANCE','SUCCEEDED','PARTIALLY_REFUNDED','REFUNDED');

CREATE TABLE payment_refunds (
    id                UUID          PRIMARY KEY,
    payment_id        UUID          NOT NULL REFERENCES payments (id),
    sale_id           UUID          NOT NULL,
    return_id         UUID,                         -- set when the refund comes from a sales return
    amount            NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    reason            VARCHAR(300),
    gateway_refund_id VARCHAR(100),
    created_by        VARCHAR(64),
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_refunds_payment ON payment_refunds (payment_id);
CREATE INDEX idx_refunds_return  ON payment_refunds (return_id);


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
