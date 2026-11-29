CREATE SEQUENCE sale_number_seq START 1;

-- Local copies of data owned by other services (kept current from product.events / customer.events)
CREATE TABLE product_info (
    product_id    UUID          PRIMARY KEY,
    sku           VARCHAR(40)   NOT NULL,
    barcode       VARCHAR(64),
    name          VARCHAR(200)  NOT NULL,
    selling_price NUMERIC(12,2) NOT NULL,
    active        BOOLEAN       NOT NULL,
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_product_info_sku  ON product_info (lower(sku));
CREATE INDEX idx_product_info_name ON product_info (lower(name));

CREATE TABLE customer_info (
    customer_id     UUID         PRIMARY KEY,
    customer_number VARCHAR(20)  NOT NULL,
    display_name    VARCHAR(200) NOT NULL,
    active          BOOLEAN      NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE sales (
    id               UUID          PRIMARY KEY,
    sale_number      VARCHAR(24)   NOT NULL UNIQUE,
    idempotency_key  VARCHAR(100)  UNIQUE,
    status           VARCHAR(20)   NOT NULL CHECK (status IN ('PENDING_STOCK','AWAITING_PAYMENT','AWAITING_CLEARANCE',
                                   'PAID','COMPLETED','CANCELLED','STOCK_FAILED','EXPIRED','COMMIT_FAILED')),
    customer_id      UUID,
    customer_name    VARCHAR(200),
    subtotal         NUMERIC(14,2) NOT NULL,
    discount_amount  NUMERIC(14,2) NOT NULL DEFAULT 0,
    tax_amount       NUMERIC(14,2) NOT NULL DEFAULT 0,
    total            NUMERIC(14,2) NOT NULL,
    notes            VARCHAR(500),
    cashier_id       VARCHAR(64)   NOT NULL,
    cashier_name     VARCHAR(120),
    paid             BOOLEAN       NOT NULL DEFAULT FALSE,
    commit_requested BOOLEAN       NOT NULL DEFAULT FALSE,
    stock_committed  BOOLEAN       NOT NULL DEFAULT FALSE,
    failure_reason   VARCHAR(500),
    cancel_reason    VARCHAR(300),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    completed_at     TIMESTAMPTZ,
    cancelled_at     TIMESTAMPTZ,
    version          BIGINT        NOT NULL DEFAULT 0,
    CHECK (total >= 0 AND discount_amount >= 0)
);
CREATE INDEX idx_sales_status   ON sales (status, created_at DESC);
CREATE INDEX idx_sales_customer ON sales (customer_id, created_at DESC);
CREATE INDEX idx_sales_created  ON sales (created_at DESC);

CREATE TABLE sale_lines (
    id           UUID          PRIMARY KEY,
    sale_id      UUID          NOT NULL REFERENCES sales (id) ON DELETE CASCADE,
    line_no      INT           NOT NULL,
    product_id   UUID          NOT NULL,
    sku          VARCHAR(40)   NOT NULL,
    product_name VARCHAR(200)  NOT NULL,
    quantity     INT           NOT NULL CHECK (quantity > 0),
    unit_price   NUMERIC(12,2) NOT NULL,
    unit_cost    NUMERIC(14,4),                     -- filled when stock is committed (cost of goods sold)
    line_total   NUMERIC(14,2) NOT NULL
);
CREATE INDEX idx_sale_lines_sale ON sale_lines (sale_id);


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
