-- Phase 14b: purchase orders, approval, goods receipts.
-- Local copy of the product data purchasing needs (from product.events).
CREATE TABLE product_info (
    product_id     UUID          PRIMARY KEY,
    sku            VARCHAR(40)   NOT NULL,
    name           VARCHAR(200)  NOT NULL,
    purchase_price NUMERIC(14,4),
    active         BOOLEAN       NOT NULL DEFAULT TRUE,
    updated_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TABLE product_branch_info (
    product_id UUID        NOT NULL,
    branch_id  UUID        NOT NULL,
    active     BOOLEAN     NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (product_id, branch_id)
);
CREATE INDEX idx_pbi_branch ON product_branch_info (branch_id) WHERE active;

-- One row: approval limits, in the business default currency.
CREATE TABLE po_policy (
    id                  SMALLINT      PRIMARY KEY CHECK (id = 1),
    tier1_limit         NUMERIC(14,2) NOT NULL DEFAULT 1000  CHECK (tier1_limit >= 0),
    tier2_limit         NUMERIC(14,2) NOT NULL DEFAULT 10000 CHECK (tier2_limit >= tier1_limit),
    allow_self_approval BOOLEAN       NOT NULL DEFAULT FALSE,
    updated_by          VARCHAR(64),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now()
);
INSERT INTO po_policy (id) VALUES (1);

CREATE SEQUENCE po_number_seq START 1;
CREATE SEQUENCE receipt_number_seq START 1;

CREATE TABLE purchase_orders (
    id               UUID          PRIMARY KEY,
    number           VARCHAR(30)   NOT NULL UNIQUE,
    branch_id        UUID          NOT NULL,
    supplier_id      UUID          NOT NULL REFERENCES suppliers (id),
    supplier_name    VARCHAR(150)  NOT NULL,
    currency         VARCHAR(3)    NOT NULL,
    status           VARCHAR(20)   NOT NULL CHECK (status IN ('DRAFT','PENDING_APPROVAL','APPROVED','PARTIALLY_RECEIVED',
                                                              'RECEIVED','CLOSED','REJECTED','CANCELLED')),
    order_date       DATE          NOT NULL,
    expected_date    DATE,
    notes            VARCHAR(1000),
    subtotal         NUMERIC(14,2) NOT NULL DEFAULT 0,
    total_converted  NUMERIC(14,2),
    approval_steps   VARCHAR(40),
    approval_index   INT           NOT NULL DEFAULT 0,
    created_by       VARCHAR(64)   NOT NULL,
    created_by_name  VARCHAR(120),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    submitted_at     TIMESTAMPTZ
);
CREATE INDEX idx_po_branch_status ON purchase_orders (branch_id, status);
CREATE INDEX idx_po_supplier ON purchase_orders (supplier_id);

CREATE TABLE po_lines (
    id                UUID          PRIMARY KEY,
    po_id             UUID          NOT NULL REFERENCES purchase_orders (id) ON DELETE CASCADE,
    line_no           INT           NOT NULL,
    product_id        UUID          NOT NULL,
    sku               VARCHAR(40)   NOT NULL,
    name              VARCHAR(200)  NOT NULL,
    quantity_ordered  INT           NOT NULL CHECK (quantity_ordered > 0),
    quantity_received INT           NOT NULL DEFAULT 0 CHECK (quantity_received >= 0),
    unit_cost         NUMERIC(14,4) NOT NULL CHECK (unit_cost >= 0)
);
CREATE INDEX idx_po_lines_po ON po_lines (po_id);

CREATE TABLE po_approvals (
    id        UUID         PRIMARY KEY,
    po_id     UUID         NOT NULL REFERENCES purchase_orders (id) ON DELETE CASCADE,
    step      VARCHAR(12)  NOT NULL,
    decision  VARCHAR(10)  NOT NULL CHECK (decision IN ('APPROVED','REJECTED')),
    by_id     VARCHAR(64)  NOT NULL,
    by_name   VARCHAR(120),
    decided_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    comment   VARCHAR(500)
);
CREATE INDEX idx_po_approvals_po ON po_approvals (po_id);

CREATE TABLE goods_receipts (
    id              UUID          PRIMARY KEY,
    number          VARCHAR(30)   NOT NULL UNIQUE,
    po_id           UUID          NOT NULL REFERENCES purchase_orders (id),
    branch_id       UUID          NOT NULL,
    po_currency     VARCHAR(3)    NOT NULL,
    branch_currency VARCHAR(3)    NOT NULL,
    rate            NUMERIC(18,8) NOT NULL,
    received_by     VARCHAR(64)   NOT NULL,
    received_by_name VARCHAR(120),
    received_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    notes           VARCHAR(500)
);
CREATE INDEX idx_receipts_po ON goods_receipts (po_id);

CREATE TABLE receipt_lines (
    id               UUID          PRIMARY KEY,
    receipt_id       UUID          NOT NULL REFERENCES goods_receipts (id) ON DELETE CASCADE,
    po_line_id       UUID          NOT NULL REFERENCES po_lines (id),
    product_id       UUID          NOT NULL,
    sku              VARCHAR(40)   NOT NULL,
    name             VARCHAR(200)  NOT NULL,
    quantity         INT           NOT NULL CHECK (quantity > 0),
    unit_cost        NUMERIC(14,4) NOT NULL,
    unit_cost_branch NUMERIC(14,4) NOT NULL
);
CREATE INDEX idx_receipt_lines_receipt ON receipt_lines (receipt_id);
