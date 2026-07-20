CREATE TABLE shipments (
    id              BIGSERIAL PRIMARY KEY,
    order_id        BIGINT NOT NULL,
    customer_id     VARCHAR(64) NOT NULL,
    status          VARCHAR(16) NOT NULL,
    carrier         VARCHAR(64) NOT NULL,
    tracking_number VARCHAR(128) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_shipments_order_id ON shipments (order_id);

-- The transactional outbox for shipping-service's own events — see ShipmentOutboxEvent/
-- ShipmentOutboxPoller. Same shape as order-service's outbox_event (docs/adr/0015).
CREATE TABLE shipment_outbox_event (
    id            BIGSERIAL PRIMARY KEY,
    aggregate_id  BIGINT NOT NULL,
    event_type    VARCHAR(64) NOT NULL,
    topic         VARCHAR(64) NOT NULL,
    partition_key VARCHAR(64) NOT NULL,
    payload       TEXT NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at  TIMESTAMPTZ
);

CREATE INDEX idx_shipment_outbox_event_unprocessed ON shipment_outbox_event (id) WHERE processed_at IS NULL;
