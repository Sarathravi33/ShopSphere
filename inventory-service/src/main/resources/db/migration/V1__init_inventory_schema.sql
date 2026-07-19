-- inventory_items is the authoritative stock count for a SKU — deliberately its own
-- table in its own database (inventory_db), not a column bolted onto catalog-service's
-- products table. Microservice boundary: catalog owns product *description*,
-- inventory owns product *availability*.
CREATE TABLE inventory_items (
    id                  BIGSERIAL PRIMARY KEY,
    sku                 VARCHAR(64) NOT NULL UNIQUE,
    available_quantity  INTEGER NOT NULL CHECK (available_quantity >= 0),
    -- Backs the @Version optimistic-locking field (see InventoryItem, and
    -- docs/adr/0009-inventory-concurrency-control.md for why pessimistic locking,
    -- not this, is the mechanism actually used by the shipped decrement path).
    version             BIGINT NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_inventory_items_sku ON inventory_items (sku);
