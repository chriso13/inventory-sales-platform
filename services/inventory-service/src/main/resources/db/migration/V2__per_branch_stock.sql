-- Phase 13c: stock is kept per branch. Existing stock belongs to the Main Branch.
ALTER TABLE stock_movements DROP CONSTRAINT stock_movements_product_id_fkey;

ALTER TABLE stock_items ADD COLUMN branch_id UUID    NOT NULL DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE stock_items ADD COLUMN assigned  BOOLEAN NOT NULL DEFAULT TRUE;   -- product is made available in this branch
ALTER TABLE stock_items DROP CONSTRAINT stock_items_pkey;
ALTER TABLE stock_items ADD PRIMARY KEY (branch_id, product_id);
ALTER TABLE stock_items ALTER COLUMN branch_id DROP DEFAULT;
CREATE INDEX idx_stock_product ON stock_items (product_id);

ALTER TABLE stock_movements ADD COLUMN branch_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE stock_movements ALTER COLUMN branch_id DROP DEFAULT;
ALTER TABLE stock_movements ADD FOREIGN KEY (branch_id, product_id) REFERENCES stock_items (branch_id, product_id);
ALTER TABLE stock_movements DROP CONSTRAINT stock_movements_type_check;
ALTER TABLE stock_movements ADD CONSTRAINT stock_movements_type_check
    CHECK (type IN ('STOCK_IN','STOCK_OUT','ADJUSTMENT','SALE','RETURN','TRANSFER_OUT','TRANSFER_IN'));
CREATE INDEX idx_movement_branch ON stock_movements (branch_id, created_at DESC);

ALTER TABLE stock_reservations ADD COLUMN branch_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE stock_reservations ALTER COLUMN branch_id DROP DEFAULT;
