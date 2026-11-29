-- Phase 5: returns and refunds
ALTER TABLE sale_lines ADD COLUMN returned_quantity INT NOT NULL DEFAULT 0 CHECK (returned_quantity >= 0);
ALTER TABLE sales      ADD COLUMN refunded_amount NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (refunded_amount >= 0);

CREATE TABLE sale_returns (
    id              UUID          PRIMARY KEY,
    sale_id         UUID          NOT NULL REFERENCES sales (id),
    amount          NUMERIC(14,2) NOT NULL CHECK (amount >= 0),
    reason          VARCHAR(300)  NOT NULL,
    status          VARCHAR(16)   NOT NULL CHECK (status IN ('REFUND_PENDING','REFUNDED','REFUND_FAILED')),
    failure_reason  VARCHAR(300),
    created_by      VARCHAR(64)   NOT NULL,
    created_by_name VARCHAR(120),
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_sale_returns_sale ON sale_returns (sale_id, created_at);

CREATE TABLE sale_return_lines (
    return_id  UUID NOT NULL REFERENCES sale_returns (id) ON DELETE CASCADE,
    product_id UUID NOT NULL,
    quantity   INT  NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (return_id, product_id)
);
