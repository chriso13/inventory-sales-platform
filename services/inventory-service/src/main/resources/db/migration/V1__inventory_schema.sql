-- inventory-service schema. Stock records are created from ProductCreated events (product data is NOT shared).
CREATE TABLE stock_items (
    product_id        UUID          PRIMARY KEY,
    sku               VARCHAR(40)   NOT NULL,
    product_name      VARCHAR(200)  NOT NULL,
    active            BOOLEAN       NOT NULL DEFAULT TRUE,
    quantity_on_hand  INT           NOT NULL DEFAULT 0 CHECK (quantity_on_hand >= 0),
    reserved_quantity INT           NOT NULL DEFAULT 0 CHECK (reserved_quantity >= 0),
    min_stock_level   INT           NOT NULL DEFAULT 0 CHECK (min_stock_level >= 0),
    average_cost      NUMERIC(14,4) NOT NULL DEFAULT 0 CHECK (average_cost >= 0),
    low_stock_alerted BOOLEAN       NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (reserved_quantity <= quantity_on_hand)
);
CREATE INDEX idx_stock_sku  ON stock_items (sku);
CREATE INDEX idx_stock_name ON stock_items (lower(product_name));

CREATE TABLE stock_movements (
    id             UUID          PRIMARY KEY,
    product_id     UUID          NOT NULL REFERENCES stock_items (product_id),
    sku            VARCHAR(40)   NOT NULL,
    type           VARCHAR(20)   NOT NULL CHECK (type IN ('STOCK_IN','STOCK_OUT','ADJUSTMENT','SALE','RETURN')),
    quantity_delta INT           NOT NULL,
    unit_cost      NUMERIC(14,4) NOT NULL,
    balance_after  INT           NOT NULL,
    reference      VARCHAR(100),
    reason         VARCHAR(300),
    performed_by   VARCHAR(64),
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_movement_product ON stock_movements (product_id, created_at DESC);
CREATE INDEX idx_movement_created ON stock_movements (created_at DESC);
CREATE INDEX idx_movement_type    ON stock_movements (type, created_at DESC);

CREATE TABLE stock_reservations (
    id         UUID        PRIMARY KEY,
    sale_id    UUID        NOT NULL UNIQUE,          -- idempotency: one reservation per sale
    status     VARCHAR(12) NOT NULL CHECK (status IN ('RESERVED','COMMITTED','RELEASED','EXPIRED')),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_reservation_expiry ON stock_reservations (expires_at) WHERE status = 'RESERVED';

CREATE TABLE stock_reservation_lines (
    reservation_id UUID NOT NULL REFERENCES stock_reservations (id) ON DELETE CASCADE,
    product_id     UUID NOT NULL,
    quantity       INT  NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (reservation_id, product_id)
);

-- Transactional outbox + idempotent inbox (same structure in every service using libs/messaging)
CREATE TABLE outbox_events (
    id           UUID         PRIMARY KEY,
    seq          BIGSERIAL    NOT NULL,
    topic        VARCHAR(100) NOT NULL,
    event_key    VARCHAR(100) NOT NULL,
    event_type   VARCHAR(100) NOT NULL,
    payload      TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    attempts     INT          NOT NULL DEFAULT 0,
    last_error   VARCHAR(500)
);
CREATE INDEX idx_outbox_pending ON outbox_events (seq) WHERE published_at IS NULL;

CREATE TABLE processed_events (
    event_id     UUID         NOT NULL,
    consumer     VARCHAR(100) NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (event_id, consumer)
);
