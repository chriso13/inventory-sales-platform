-- Phase 13c: every sale belongs to the branch where it was made, and products are sellable only where assigned.
ALTER TABLE sales ADD COLUMN branch_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE sales ALTER COLUMN branch_id DROP DEFAULT;
CREATE INDEX idx_sales_branch ON sales (branch_id, created_at DESC);

CREATE TABLE product_branch_info (
    product_id     UUID          NOT NULL,
    branch_id      UUID          NOT NULL,
    price_override NUMERIC(12,2),
    active         BOOLEAN       NOT NULL DEFAULT TRUE,
    updated_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    PRIMARY KEY (product_id, branch_id)
);
CREATE INDEX idx_pbi_branch ON product_branch_info (branch_id) WHERE active;

-- Existing products are available in the Main Branch.
INSERT INTO product_branch_info (product_id, branch_id)
SELECT product_id, '00000000-0000-0000-0000-0000000000b1' FROM product_info;
