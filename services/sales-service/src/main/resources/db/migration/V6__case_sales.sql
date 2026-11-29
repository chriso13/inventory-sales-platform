-- Wholesale products can be sold by the case at the case price. Lines now carry their unit (UNIT or CASE).
ALTER TABLE product_info ADD COLUMN product_type   VARCHAR(10) NOT NULL DEFAULT 'RETAIL';
ALTER TABLE product_info ADD COLUMN units_per_case INT;
ALTER TABLE product_info ADD COLUMN case_price     NUMERIC(12,2);

ALTER TABLE sale_lines ADD COLUMN unit           VARCHAR(4) NOT NULL DEFAULT 'UNIT' CHECK (unit IN ('UNIT','CASE'));
ALTER TABLE sale_lines ADD COLUMN units_per_case INT;

ALTER TABLE sale_return_lines ADD COLUMN unit VARCHAR(4) NOT NULL DEFAULT 'UNIT' CHECK (unit IN ('UNIT','CASE'));
ALTER TABLE sale_return_lines DROP CONSTRAINT sale_return_lines_pkey;
ALTER TABLE sale_return_lines ADD PRIMARY KEY (return_id, product_id, unit);
