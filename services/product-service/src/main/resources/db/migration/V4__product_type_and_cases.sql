-- Wholesale / retail classification. A WHOLESALE product is bought and held in cases (boxes) of units_per_case single units;
-- case_price and case_cost are per case. purchase_price and selling_price stay per single unit (the retail side).
-- Every existing product stays RETAIL.
ALTER TABLE products ADD COLUMN product_type   VARCHAR(10)   NOT NULL DEFAULT 'RETAIL' CHECK (product_type IN ('RETAIL', 'WHOLESALE'));
ALTER TABLE products ADD COLUMN units_per_case INT            CHECK (units_per_case IS NULL OR units_per_case >= 2);
ALTER TABLE products ADD COLUMN case_price     NUMERIC(12,2)  CHECK (case_price IS NULL OR case_price >= 0);
ALTER TABLE products ADD COLUMN case_cost      NUMERIC(12,2)  CHECK (case_cost IS NULL OR case_cost >= 0);
ALTER TABLE products ADD CONSTRAINT products_wholesale_complete CHECK
    (product_type = 'RETAIL' OR (units_per_case IS NOT NULL AND case_price IS NOT NULL AND case_cost IS NOT NULL));
CREATE INDEX idx_products_type ON products (product_type);
