-- Wholesale cases and wholesale-to-retail conversion.
-- stock_items.quantity_on_hand stays the number of SINGLE retail units (what the POS sells).
-- case_on_hand is the number of CASES (boxes) of a WHOLESALE product held in the branch; units_per_case comes from product-service.
ALTER TABLE stock_items ADD COLUMN product_type      VARCHAR(10)   NOT NULL DEFAULT 'RETAIL' CHECK (product_type IN ('RETAIL','WHOLESALE'));
ALTER TABLE stock_items ADD COLUMN units_per_case    INT           CHECK (units_per_case IS NULL OR units_per_case >= 2);
ALTER TABLE stock_items ADD COLUMN case_on_hand      INT           NOT NULL DEFAULT 0 CHECK (case_on_hand >= 0);
ALTER TABLE stock_items ADD COLUMN case_average_cost NUMERIC(14,4) NOT NULL DEFAULT 0 CHECK (case_average_cost >= 0);

-- Movements of cases are counted in cases (unit = 'CASE'); all other movements are in single units (unit = 'UNIT').
ALTER TABLE stock_movements ADD COLUMN unit VARCHAR(4) NOT NULL DEFAULT 'UNIT' CHECK (unit IN ('UNIT','CASE'));
ALTER TABLE stock_movements DROP CONSTRAINT stock_movements_type_check;
ALTER TABLE stock_movements ADD CONSTRAINT stock_movements_type_check
    CHECK (type IN ('STOCK_IN','STOCK_OUT','ADJUSTMENT','SALE','RETURN','TRANSFER_OUT','TRANSFER_IN',
                    'CASE_STOCK_IN','CASE_ADJUSTMENT','CONVERSION_OUT','CONVERSION_IN'));

CREATE SEQUENCE conversion_number_seq START 1;

-- One row per conversion: the audit record (who, when, what, balances before and after). Never updated or deleted.
CREATE TABLE stock_conversions (
    id               UUID          PRIMARY KEY,
    number           VARCHAR(24)   NOT NULL UNIQUE,
    branch_id        UUID          NOT NULL,
    product_id       UUID          NOT NULL,
    sku              VARCHAR(40)   NOT NULL,
    product_name     VARCHAR(200)  NOT NULL,
    cases_converted  INT           NOT NULL CHECK (cases_converted > 0),
    units_per_case   INT           NOT NULL CHECK (units_per_case >= 2),
    units_added      INT           NOT NULL CHECK (units_added > 0),
    wholesale_before INT           NOT NULL,
    wholesale_after  INT           NOT NULL CHECK (wholesale_after >= 0),
    retail_before    INT           NOT NULL,
    retail_after     INT           NOT NULL,
    case_cost        NUMERIC(14,4) NOT NULL,
    unit_cost        NUMERIC(14,4) NOT NULL,
    idempotency_key  VARCHAR(100)  NOT NULL UNIQUE,      -- a repeated request (double click, retry) cannot convert twice
    notes            VARCHAR(300),
    performed_by     VARCHAR(64)   NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (units_added = cases_converted * units_per_case),
    CHECK (wholesale_after = wholesale_before - cases_converted),
    CHECK (retail_after = retail_before + units_added)
);
CREATE INDEX idx_conversion_branch  ON stock_conversions (branch_id, created_at DESC);
CREATE INDEX idx_conversion_product ON stock_conversions (product_id, created_at DESC);
CREATE INDEX idx_conversion_user    ON stock_conversions (performed_by, created_at DESC);
