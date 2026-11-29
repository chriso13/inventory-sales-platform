-- Phase 13c: a product is made available in each branch separately, with an optional price for that branch.
-- The product master (name, SKU, cost, business-wide selling price) stays shared by the whole business.
CREATE TABLE product_branches (
    product_id     UUID          NOT NULL REFERENCES products (id),
    branch_id      UUID          NOT NULL,
    price_override NUMERIC(12,2) CHECK (price_override IS NULL OR price_override >= 0),
    active         BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    PRIMARY KEY (product_id, branch_id)
);
CREATE INDEX idx_product_branches_branch ON product_branches (branch_id) WHERE active;

-- Existing products belong to the Main Branch.
INSERT INTO product_branches (product_id, branch_id)
SELECT id, '00000000-0000-0000-0000-0000000000b1' FROM products WHERE deleted_at IS NULL;
