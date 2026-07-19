CREATE TABLE orders (
    id           BIGSERIAL PRIMARY KEY,
    customer_id  VARCHAR(64) NOT NULL,
    status       VARCHAR(32) NOT NULL,
    total_amount NUMERIC(12, 2) NOT NULL CHECK (total_amount >= 0),
    expedited    BOOLEAN NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_orders_customer_id ON orders (customer_id);
CREATE INDEX idx_orders_status ON orders (status);

CREATE TABLE order_items (
    id         BIGSERIAL PRIMARY KEY,
    order_id   BIGINT NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id VARCHAR(64) NOT NULL,
    quantity   INTEGER NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(12, 2) NOT NULL
);

CREATE INDEX idx_order_items_order_id ON order_items (order_id);

-- Written via REQUIRES_NEW, deliberately independent of the order's own transaction —
-- see OrderAuditService. No foreign key to orders(id): an audit row must be able to
-- outlive a rolled-back order insert, so it can't reference a row that (in the
-- rollback case) never actually committed.
CREATE TABLE order_audit_log (
    id         BIGSERIAL PRIMARY KEY,
    order_id   BIGINT NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    details    TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_order_audit_log_order_id ON order_audit_log (order_id);

-- The transactional outbox — see OutboxEvent/OutboxPoller. processed_at IS NULL is
-- exactly the poller's "still needs publishing" query.
CREATE TABLE outbox_event (
    id            BIGSERIAL PRIMARY KEY,
    aggregate_id  BIGINT NOT NULL,
    event_type    VARCHAR(64) NOT NULL,
    partition_key VARCHAR(64) NOT NULL,
    payload       TEXT NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at  TIMESTAMPTZ
);

CREATE INDEX idx_outbox_event_unprocessed ON outbox_event (id) WHERE processed_at IS NULL;
