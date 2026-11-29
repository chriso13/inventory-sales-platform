-- Phase 18: wholesale price and quantity breaks (business-wide, like the selling price).
ALTER TABLE products ADD COLUMN wholesale_price NUMERIC(12,2) CHECK (wholesale_price IS NULL OR wholesale_price >= 0);

CREATE TABLE product_price_tiers (
    product_id   UUID          NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    min_quantity INT           NOT NULL CHECK (min_quantity >= 2),
    unit_price   NUMERIC(12,2) NOT NULL CHECK (unit_price >= 0),
    PRIMARY KEY (product_id, min_quantity)
);
