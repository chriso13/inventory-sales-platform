-- Phase 18: local copies of the wholesale price, quantity breaks and the customer price level.
ALTER TABLE product_info ADD COLUMN wholesale_price NUMERIC(12,2);
ALTER TABLE customer_info ADD COLUMN price_level VARCHAR(10) NOT NULL DEFAULT 'RETAIL';

CREATE TABLE product_info_tiers (
    product_id   UUID          NOT NULL REFERENCES product_info (product_id) ON DELETE CASCADE,
    min_quantity INT           NOT NULL,
    unit_price   NUMERIC(12,2) NOT NULL,
    PRIMARY KEY (product_id, min_quantity)
);
