-- Customers copied from customer.events (this service never reads another service's database)
CREATE TABLE customer_refs (
    customer_id     UUID         PRIMARY KEY,
    customer_number VARCHAR(30),
    display_name    VARCHAR(200) NOT NULL,
    email           VARCHAR(200),
    active          BOOLEAN      NOT NULL DEFAULT TRUE
);

-- One credit account per customer. outstanding <= credit_limit is enforced by the database itself,
-- so even a bug or two simultaneous purchases can never push a customer over the limit.
CREATE TABLE credit_accounts (
    id                UUID          PRIMARY KEY,
    account_number    VARCHAR(20)   NOT NULL UNIQUE,
    customer_id       UUID          NOT NULL UNIQUE,
    credit_limit      NUMERIC(14,2) NOT NULL CHECK (credit_limit >= 0),
    outstanding       NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (outstanding >= 0),
    total_credit_used NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (total_credit_used >= 0),
    total_repaid      NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (total_repaid >= 0),
    status            VARCHAR(10)   NOT NULL CHECK (status IN ('ACTIVE','SUSPENDED','CLOSED')),
    approved_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    expires_on        DATE,
    approved_by       VARCHAR(120),
    notes             VARCHAR(500),
    alert_level       INT           NOT NULL DEFAULT 0 CHECK (alert_level IN (0, 80, 100)),
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT ck_within_limit CHECK (outstanding <= credit_limit)
);
CREATE INDEX idx_credit_accounts_status ON credit_accounts (status);

-- What a sale costs, copied from SaleAwaitingPayment (same idea as payment-service's sale_accounts)
CREATE TABLE credit_sale_refs (
    sale_id     UUID          PRIMARY KEY,
    sale_number VARCHAR(24)   NOT NULL,
    customer_id UUID,
    total       NUMERIC(14,2) NOT NULL CHECK (total >= 0),
    state       VARCHAR(10)   NOT NULL CHECK (state IN ('OPEN','CLOSED','CREDIT')),
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- A purchase made on credit. remaining = what is still unpaid of it; repayments clear the oldest due date first.
CREATE TABLE credit_purchases (
    id               UUID          PRIMARY KEY,
    account_id       UUID          NOT NULL REFERENCES credit_accounts (id),
    sale_id          UUID          NOT NULL UNIQUE,
    sale_number      VARCHAR(24)   NOT NULL,
    amount           NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    remaining        NUMERIC(14,2) NOT NULL CHECK (remaining >= 0),
    status           VARCHAR(10)   NOT NULL CHECK (status IN ('OPEN','PAID','REVERSED')),
    purchased_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    due_date         DATE          NOT NULL,
    lines_json       TEXT,                      -- products bought, filled when SaleCompleted arrives
    last_reminded_on DATE,
    created_by       VARCHAR(64),
    created_by_name  VARCHAR(120),
    CONSTRAINT ck_remaining_le_amount CHECK (remaining <= amount)
);
CREATE INDEX idx_credit_purchases_account ON credit_purchases (account_id, purchased_at DESC);
CREATE INDEX idx_credit_purchases_open ON credit_purchases (due_date) WHERE status = 'OPEN';

-- A repayment. Only SUCCEEDED repayments change the balance; PENDING (check not cleared, card not confirmed)
-- and FAILED ones never restore credit.
CREATE TABLE credit_payments (
    id               UUID          PRIMARY KEY,
    reference        VARCHAR(30)   NOT NULL UNIQUE,      -- transaction reference, e.g. CP-2026-000012
    account_id       UUID          NOT NULL REFERENCES credit_accounts (id),
    customer_id      UUID          NOT NULL,
    amount           NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    method           VARCHAR(12)   NOT NULL CHECK (method IN ('CASH','CHECK','CREDIT_CARD')),
    status           VARCHAR(10)   NOT NULL CHECK (status IN ('PENDING','SUCCEEDED','FAILED')),
    full_payment     BOOLEAN       NOT NULL DEFAULT FALSE,
    idempotency_key  VARCHAR(100)  UNIQUE,
    check_number     VARCHAR(40),
    check_bank       VARCHAR(100),
    card_intent_id   VARCHAR(100),
    failure_reason   VARCHAR(500),
    remaining_after  NUMERIC(14,2),                      -- outstanding balance right after it succeeded
    created_by       VARCHAR(64),
    created_by_name  VARCHAR(120),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    completed_at     TIMESTAMPTZ
);
CREATE INDEX idx_credit_payments_account ON credit_payments (account_id, created_at DESC);
CREATE UNIQUE INDEX uq_credit_live_check ON credit_payments (lower(check_bank), check_number)
    WHERE method = 'CHECK' AND status IN ('PENDING','SUCCEEDED');

-- Which purchase each repayment paid (and how much)
CREATE TABLE credit_allocations (
    payment_id  UUID          NOT NULL REFERENCES credit_payments (id),
    purchase_id UUID          NOT NULL REFERENCES credit_purchases (id),
    amount      NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    PRIMARY KEY (payment_id, purchase_id)
);
CREATE INDEX idx_credit_alloc_purchase ON credit_allocations (purchase_id);

-- The ledger: every change of an account, in order, never edited and never deleted.
CREATE TABLE credit_transactions (
    id               UUID          PRIMARY KEY,
    seq              BIGSERIAL     NOT NULL,
    account_id       UUID          NOT NULL REFERENCES credit_accounts (id),
    type             VARCHAR(16)   NOT NULL CHECK (type IN ('ACCOUNT_OPENED','LIMIT_CHANGE','PURCHASE','REPAYMENT',
                                   'REVERSAL','STATUS_CHANGE','PAYMENT_FAILED')),
    amount           NUMERIC(14,2) NOT NULL,             -- purchase / repayment / reversal amount; new limit for LIMIT_CHANGE
    outstanding_after NUMERIC(14,2) NOT NULL,
    available_after  NUMERIC(14,2) NOT NULL,
    limit_after      NUMERIC(14,2) NOT NULL,
    status_after     VARCHAR(10)   NOT NULL,
    reference_id     UUID,
    reference_number VARCHAR(30),
    description      VARCHAR(400),
    created_by       VARCHAR(64),
    created_by_name  VARCHAR(120),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_credit_tx_account ON credit_transactions (account_id, created_at, seq);

CREATE FUNCTION credit_ledger_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'credit_transactions is append-only';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_credit_ledger_append_only BEFORE UPDATE OR DELETE ON credit_transactions
    FOR EACH ROW EXECUTE FUNCTION credit_ledger_is_append_only();

-- One row of settings: due dates and reminders chosen by the administrator
CREATE TABLE credit_settings (
    id                   INT          PRIMARY KEY CHECK (id = 1),
    payment_term_days    INT          NOT NULL DEFAULT 30 CHECK (payment_term_days BETWEEN 1 AND 365),
    reminder_days_before INT          NOT NULL DEFAULT 3  CHECK (reminder_days_before BETWEEN 0 AND 60),
    reminders_enabled    BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by           VARCHAR(120)
);
INSERT INTO credit_settings (id) VALUES (1);

CREATE SEQUENCE credit_account_seq START 1;
CREATE SEQUENCE credit_payment_seq START 1;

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
