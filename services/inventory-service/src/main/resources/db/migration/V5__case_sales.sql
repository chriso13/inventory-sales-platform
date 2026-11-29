-- Wholesale products can be sold by the case straight from the case stock (no conversion needed).
-- Cases held for pending sales are tracked apart from the single units held.
ALTER TABLE stock_items ADD COLUMN case_reserved INT NOT NULL DEFAULT 0 CHECK (case_reserved >= 0);
ALTER TABLE stock_items ADD CONSTRAINT stock_items_case_reserved_chk CHECK (case_reserved <= case_on_hand);

-- A reservation line is now per (product, unit): the same product can be held in cases and in units in one sale.
ALTER TABLE stock_reservation_lines ADD COLUMN unit VARCHAR(4) NOT NULL DEFAULT 'UNIT' CHECK (unit IN ('UNIT','CASE'));
ALTER TABLE stock_reservation_lines DROP CONSTRAINT stock_reservation_lines_pkey;
ALTER TABLE stock_reservation_lines ADD PRIMARY KEY (reservation_id, product_id, unit);

ALTER TABLE stock_movements DROP CONSTRAINT stock_movements_type_check;
ALTER TABLE stock_movements ADD CONSTRAINT stock_movements_type_check
    CHECK (type IN ('STOCK_IN','STOCK_OUT','ADJUSTMENT','SALE','RETURN','TRANSFER_OUT','TRANSFER_IN',
                    'CASE_STOCK_IN','CASE_ADJUSTMENT','CONVERSION_OUT','CONVERSION_IN','CASE_SALE','CASE_RETURN'));
