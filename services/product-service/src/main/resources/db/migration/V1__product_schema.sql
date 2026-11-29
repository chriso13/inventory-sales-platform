-- product-service schema
CREATE TABLE categories (
    id          UUID         PRIMARY KEY,
    name        VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    parent_id   UUID         REFERENCES categories (id),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
-- unique name per level (root categories share the all-zero parent key)
CREATE UNIQUE INDEX uq_category_sibling
    ON categories (lower(name), COALESCE(parent_id, '00000000-0000-0000-0000-000000000000'::uuid));
CREATE INDEX idx_category_parent ON categories (parent_id);

CREATE TABLE suppliers (
    id           UUID         PRIMARY KEY,
    name         VARCHAR(150) NOT NULL,
    contact_name VARCHAR(120),
    email        VARCHAR(254),
    phone        VARCHAR(30),
    address      VARCHAR(300),
    active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_supplier_name ON suppliers (lower(name));

CREATE TABLE products (
    id             UUID          PRIMARY KEY,
    sku            VARCHAR(40)   NOT NULL UNIQUE,
    barcode        VARCHAR(48)   UNIQUE,
    name           VARCHAR(200)  NOT NULL,
    description    VARCHAR(2000),
    category_id    UUID          NOT NULL REFERENCES categories (id),
    supplier_id    UUID          REFERENCES suppliers (id),
    purchase_price NUMERIC(12,2) NOT NULL CHECK (purchase_price >= 0),
    selling_price  NUMERIC(12,2) NOT NULL CHECK (selling_price >= 0),
    image_url      VARCHAR(500),
    status         VARCHAR(10)   NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE')),
    deleted_at     TIMESTAMPTZ,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_products_category ON products (category_id);
CREATE INDEX idx_products_supplier ON products (supplier_id);
CREATE INDEX idx_products_name     ON products (lower(name));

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
