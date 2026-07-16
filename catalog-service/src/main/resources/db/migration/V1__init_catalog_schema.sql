CREATE TABLE products (
    id             BIGSERIAL PRIMARY KEY,
    sku            VARCHAR(64)  NOT NULL UNIQUE,
    name           VARCHAR(255) NOT NULL,
    description    TEXT,
    category       VARCHAR(64)  NOT NULL,
    price          NUMERIC(12, 2) NOT NULL CHECK (price >= 0),
    stock_quantity INTEGER NOT NULL DEFAULT 0 CHECK (stock_quantity >= 0),
    active         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_products_category ON products (category);
CREATE INDEX idx_products_price ON products (price);

-- Minimal demonstration harness for the N+1 reproduce-then-fix exercise (Phase 1)
-- only. This is NOT the real Order domain — that arrives in Phase 5 (order-service)
-- with its own dedicated order_db and a real Saga-driven lifecycle. Table names are
-- prefixed demo_ specifically so nothing here is mistaken for that later, real schema.
CREATE TABLE demo_orders (
    id          BIGSERIAL PRIMARY KEY,
    customer_id VARCHAR(64) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE demo_order_items (
    id                BIGSERIAL PRIMARY KEY,
    order_id          BIGINT NOT NULL REFERENCES demo_orders (id) ON DELETE CASCADE,
    product_id        BIGINT NOT NULL REFERENCES products (id),
    quantity          INTEGER NOT NULL CHECK (quantity > 0),
    price_at_purchase NUMERIC(12, 2) NOT NULL
);

CREATE INDEX idx_demo_order_items_order_id ON demo_order_items (order_id);
CREATE INDEX idx_demo_order_items_product_id ON demo_order_items (product_id);
