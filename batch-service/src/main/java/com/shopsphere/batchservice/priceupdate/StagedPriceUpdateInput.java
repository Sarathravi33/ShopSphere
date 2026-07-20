package com.shopsphere.batchservice.priceupdate;

import java.math.BigDecimal;

/** One row read from bulk-import-service's own bulk_import_db (a read-only cross-service datasource, see docs/adr/0026). */
public record StagedPriceUpdateInput(String sku, String name, String category, BigDecimal price) {
}
