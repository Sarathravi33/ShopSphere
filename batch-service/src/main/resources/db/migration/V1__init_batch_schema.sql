-- batch-service's own domain output — Spring Batch's own metadata schema
-- (BATCH_JOB_INSTANCE etc.) is initialized separately via
-- spring.batch.jdbc.initialize-schema, not by this migration.

-- One row per settled order, written by the settlement Job's chunk step.
-- order_id/customer_id are read from order-service's order_db (a read-only
-- cross-service datasource, see docs/adr/0026) — no foreign key, since this
-- database has no orders table of its own.
CREATE TABLE settlement (
    id             BIGSERIAL PRIMARY KEY,
    order_id       BIGINT NOT NULL,
    customer_id    VARCHAR(64) NOT NULL,
    items_subtotal NUMERIC(12, 2) NOT NULL,
    tax_amount     NUMERIC(12, 2) NOT NULL,
    total_settled  NUMERIC(12, 2) NOT NULL,
    settlement_run VARCHAR(128) NOT NULL,
    settled_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX idx_settlement_order_id_run ON settlement (order_id, settlement_run);
CREATE INDEX idx_settlement_run ON settlement (settlement_run);

-- Destination of the bulk price-update Job — a snapshot of what the catalog SHOULD
-- look like after applying bulk-import-service's staged price updates (Phase 9's
-- staged_product_row, read via another read-only cross-service datasource). This is
-- deliberately NOT a write into catalog-service's own products table — applying this
-- snapshot to the real catalog is a distinct, out-of-scope step for a future phase
-- (via an event or a dedicated catalog-service endpoint), not a direct cross-service
-- database write. See docs/adr/0026.
CREATE TABLE product_price_snapshot (
    sku         VARCHAR(64) PRIMARY KEY,
    name        VARCHAR(255) NOT NULL,
    category    VARCHAR(64) NOT NULL,
    old_price   NUMERIC(12, 2) NOT NULL,
    new_price   NUMERIC(12, 2) NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
