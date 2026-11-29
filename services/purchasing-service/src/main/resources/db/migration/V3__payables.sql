-- Phase 15: accounts payable (supplier bills and payments).
CREATE SEQUENCE bill_number_seq START 1;
CREATE SEQUENCE supplier_payment_seq START 1;

CREATE TABLE supplier_bills (
    id                  UUID          PRIMARY KEY,
    number              VARCHAR(30)   NOT NULL UNIQUE,
    branch_id           UUID          NOT NULL,
    supplier_id         UUID          NOT NULL REFERENCES suppliers (id),
    supplier_name       VARCHAR(150)  NOT NULL,
    po_id               UUID          REFERENCES purchase_orders (id),
    po_number           VARCHAR(30),
    supplier_invoice_no VARCHAR(60)   NOT NULL,
    currency            VARCHAR(3)    NOT NULL,
    invoice_date        DATE          NOT NULL,
    due_date            DATE          NOT NULL,
    subtotal            NUMERIC(14,2) NOT NULL CHECK (subtotal >= 0),
    tax                 NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (tax >= 0),
    total               NUMERIC(14,2) NOT NULL CHECK (total > 0),
    amount_paid         NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (amount_paid >= 0),
    -- value of the goods received on the linked order (order currency), kept to show the difference with the bill
    received_value      NUMERIC(14,2),
    status              VARCHAR(16)   NOT NULL CHECK (status IN ('OPEN','PARTIALLY_PAID','PAID','VOID')),
    notes               VARCHAR(500),
    void_reason         VARCHAR(300),
    created_by          VARCHAR(64)   NOT NULL,
    created_by_name     VARCHAR(120),
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (amount_paid <= total)
);
-- the same supplier invoice number cannot be entered twice (a voided bill frees it)
CREATE UNIQUE INDEX uq_bill_supplier_invoice ON supplier_bills (supplier_id, lower(supplier_invoice_no))
    WHERE status <> 'VOID';
CREATE INDEX idx_bill_branch_status ON supplier_bills (branch_id, status, due_date);
CREATE INDEX idx_bill_supplier ON supplier_bills (supplier_id);

CREATE TABLE supplier_payments (
    id             UUID          PRIMARY KEY,
    number         VARCHAR(30)   NOT NULL UNIQUE,
    bill_id        UUID          NOT NULL REFERENCES supplier_bills (id),
    branch_id      UUID          NOT NULL,
    amount         NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    method         VARCHAR(16)   NOT NULL CHECK (method IN ('CASH','CHECK','BANK_TRANSFER','CARD')),
    paid_on        DATE          NOT NULL,
    reference      VARCHAR(80),
    paid_by        VARCHAR(64)   NOT NULL,
    paid_by_name   VARCHAR(120),
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    voided         BOOLEAN       NOT NULL DEFAULT FALSE,
    void_reason    VARCHAR(300),
    voided_by_name VARCHAR(120),
    voided_at      TIMESTAMPTZ
);
CREATE INDEX idx_supplier_payments_bill ON supplier_payments (bill_id);
