-- Phase 13c-2: stock transfers between branches.
-- REQUESTED -> APPROVED (stock left the sender, in transit) -> RECEIVED (stock entered the receiver)
-- or REJECTED / CANCELLED while still REQUESTED.
CREATE SEQUENCE transfer_number_seq START 1;

CREATE TABLE stock_transfers (
    id             UUID         PRIMARY KEY,
    number         VARCHAR(24)  NOT NULL UNIQUE,
    from_branch_id UUID         NOT NULL,
    to_branch_id   UUID         NOT NULL,
    status         VARCHAR(12)  NOT NULL CHECK (status IN ('REQUESTED','APPROVED','RECEIVED','REJECTED','CANCELLED')),
    notes          VARCHAR(300),
    reject_reason  VARCHAR(300),
    requested_by   VARCHAR(64),
    requested_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    approved_by    VARCHAR(64),
    approved_at    TIMESTAMPTZ,
    received_by    VARCHAR(64),
    received_at    TIMESTAMPTZ,
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (from_branch_id <> to_branch_id)
);
CREATE INDEX idx_transfers_from ON stock_transfers (from_branch_id, requested_at DESC);
CREATE INDEX idx_transfers_to   ON stock_transfers (to_branch_id, requested_at DESC);

CREATE TABLE stock_transfer_lines (
    transfer_id       UUID          NOT NULL REFERENCES stock_transfers (id) ON DELETE CASCADE,
    product_id        UUID          NOT NULL,
    sku               VARCHAR(40)   NOT NULL,
    product_name      VARCHAR(200)  NOT NULL,
    quantity          INT           NOT NULL CHECK (quantity > 0),
    received_quantity INT           CHECK (received_quantity >= 0),
    unit_cost         NUMERIC(14,4),
    PRIMARY KEY (transfer_id, product_id)
);
