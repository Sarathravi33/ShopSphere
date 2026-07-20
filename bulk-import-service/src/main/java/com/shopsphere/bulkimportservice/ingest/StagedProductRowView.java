package com.shopsphere.bulkimportservice.ingest;

import java.math.BigDecimal;
import java.time.Instant;

/** API-facing projection of {@link StagedProductRow} — never expose the JPA entity directly. */
public record StagedProductRowView(
        Long id, String sku, String name, String category, BigDecimal price,
        int stockQuantity, String sourceFile, Instant importedAt
) {
    public static StagedProductRowView from(StagedProductRow row) {
        return new StagedProductRowView(
                row.getId(), row.getSku(), row.getName(), row.getCategory(),
                row.getPrice(), row.getStockQuantity(), row.getSourceFile(), row.getImportedAt()
        );
    }
}
