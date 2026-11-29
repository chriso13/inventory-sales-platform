-- Phase 18: a customer buys at retail prices or at wholesale prices.
ALTER TABLE customers ADD COLUMN price_level VARCHAR(10) NOT NULL DEFAULT 'RETAIL'
    CHECK (price_level IN ('RETAIL','WHOLESALE'));
