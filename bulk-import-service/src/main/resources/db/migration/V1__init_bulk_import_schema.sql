-- Staging area for merchant bulk product uploads — batch-service (Phase 10) reads
-- unprocessed rows from here for its bulk price-update job. This table is deliberately
-- NOT the catalog-service `products` table: bulk-import-service owns its own database
-- (true microservice isolation), so an ingested row is staged here first and applied
-- to the real catalog by whatever downstream process consumes it.
CREATE TABLE staged_product_row (
    id              BIGSERIAL PRIMARY KEY,
    sku             VARCHAR(64) NOT NULL,
    name            VARCHAR(255) NOT NULL,
    category        VARCHAR(64) NOT NULL,
    price           NUMERIC(12, 2) NOT NULL,
    stock_quantity  INTEGER NOT NULL,
    source_file     VARCHAR(255) NOT NULL,
    imported_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at    TIMESTAMPTZ
);

CREATE INDEX idx_staged_product_row_unprocessed ON staged_product_row (id) WHERE processed_at IS NULL;
CREATE INDEX idx_staged_product_row_sku ON staged_product_row (sku);
