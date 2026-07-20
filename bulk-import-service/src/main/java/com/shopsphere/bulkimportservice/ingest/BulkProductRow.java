package com.shopsphere.bulkimportservice.ingest;

import java.math.BigDecimal;

/** One parsed, validated row from a bulk product upload CSV. */
public record BulkProductRow(String sku, String name, String category, BigDecimal price, int stockQuantity) {
}
