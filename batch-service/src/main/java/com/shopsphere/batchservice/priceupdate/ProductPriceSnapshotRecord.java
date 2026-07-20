package com.shopsphere.batchservice.priceupdate;

import java.math.BigDecimal;

/** The markup-applied output, upserted into batch-service's own product_price_snapshot table — not a write into catalog-service's real products table, see docs/adr/0026. */
public record ProductPriceSnapshotRecord(String sku, String name, String category, BigDecimal oldPrice, BigDecimal newPrice) {
}
