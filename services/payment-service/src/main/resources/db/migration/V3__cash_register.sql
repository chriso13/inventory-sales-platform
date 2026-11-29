-- Phase 17: cash register. Registers belong to a branch; a shift is one cashier's session on one register.
CREATE SEQUENCE shift_number_seq START 1;

CREATE TABLE registers (
    id         UUID         PRIMARY KEY,
    branch_id  UUID         NOT NULL,
    name       VARCHAR(60)  NOT NULL,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_register_name ON registers (branch_id, lower(name));

CREATE TABLE register_shifts (
    id               UUID          PRIMARY KEY,
    number           VARCHAR(20)   NOT NULL UNIQUE,
    register_id      UUID          NOT NULL REFERENCES registers (id),
    register_name    VARCHAR(60)   NOT NULL,
    branch_id        UUID          NOT NULL,
    status           VARCHAR(8)    NOT NULL CHECK (status IN ('OPEN','CLOSED')),
    opened_by        VARCHAR(64)   NOT NULL,
    opened_by_name   VARCHAR(120),
    opened_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    opening_float    NUMERIC(14,2) NOT NULL CHECK (opening_float >= 0),
    closed_by        VARCHAR(64),
    closed_by_name   VARCHAR(120),
    closed_at        TIMESTAMPTZ,
    counted_cash     NUMERIC(14,2) CHECK (counted_cash >= 0),
    expected_cash    NUMERIC(14,2),
    variance         NUMERIC(14,2),
    notes            VARCHAR(500),
    review_required  BOOLEAN       NOT NULL DEFAULT FALSE,
    reviewed_by_name VARCHAR(120),
    reviewed_at      TIMESTAMPTZ,
    review_note      VARCHAR(300)
);
-- one open shift per register and one per cashier, enforced by the database
CREATE UNIQUE INDEX uq_open_shift_register ON register_shifts (register_id) WHERE status = 'OPEN';
CREATE UNIQUE INDEX uq_open_shift_user ON register_shifts (opened_by) WHERE status = 'OPEN';
CREATE INDEX idx_shifts_branch ON register_shifts (branch_id, opened_at DESC);

CREATE TABLE cash_movements (
    id              UUID          PRIMARY KEY,
    shift_id        UUID          NOT NULL REFERENCES register_shifts (id),
    type            VARCHAR(10)   NOT NULL CHECK (type IN ('PAID_IN','PAID_OUT')),
    amount          NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    reason          VARCHAR(200)  NOT NULL,
    created_by      VARCHAR(64)   NOT NULL,
    created_by_name VARCHAR(120),
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_cash_movements_shift ON cash_movements (shift_id);

CREATE TABLE register_settings (
    id                          SMALLINT      PRIMARY KEY CHECK (id = 1),
    require_shift_for_cash      BOOLEAN       NOT NULL DEFAULT FALSE,
    variance_tolerance          NUMERIC(14,2) NOT NULL DEFAULT 5.00 CHECK (variance_tolerance >= 0)
);
INSERT INTO register_settings (id) VALUES (1);

-- cash taken and handed back is tagged with the shift that was open
ALTER TABLE payments        ADD COLUMN shift_id UUID;
ALTER TABLE payment_refunds ADD COLUMN shift_id UUID;
CREATE INDEX idx_payments_shift ON payments (shift_id) WHERE shift_id IS NOT NULL;
CREATE INDEX idx_refunds_shift  ON payment_refunds (shift_id) WHERE shift_id IS NOT NULL;

-- the Main Branch starts with one register
INSERT INTO registers (id, branch_id, name)
VALUES ('00000000-0000-0000-0000-0000000000c1', '00000000-0000-0000-0000-0000000000b1', 'Register 1');
