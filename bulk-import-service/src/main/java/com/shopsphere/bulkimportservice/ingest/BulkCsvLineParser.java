package com.shopsphere.bulkimportservice.ingest;

import java.math.BigDecimal;

/**
 * Parses one bulk-upload CSV line: {@code sku,name,category,price,stockQuantity}. A
 * plain, framework-free utility deliberately — both {@link NaiveBulkCsvReader} and
 * {@link StreamingBulkCsvReader} need to run inside a bare forked JVM with a
 * constrained heap (see the OOM-reproduction test), where booting a Spring context
 * isn't an option.
 */
public final class BulkCsvLineParser {

    private BulkCsvLineParser() {
    }

    public static BulkProductRow parse(String line) {
        String[] parts = line.split(",", -1);
        if (parts.length != 5) {
            throw new CsvRowParseException("expected 5 columns, got " + parts.length + ": " + line);
        }
        String sku = parts[0].trim();
        String name = parts[1].trim();
        String category = parts[2].trim();
        if (sku.isEmpty() || name.isEmpty() || category.isEmpty()) {
            throw new CsvRowParseException("sku/name/category must not be blank: " + line);
        }
        try {
            BigDecimal price = new BigDecimal(parts[3].trim());
            int stockQuantity = Integer.parseInt(parts[4].trim());
            return new BulkProductRow(sku, name, category, price, stockQuantity);
        } catch (NumberFormatException e) {
            throw new CsvRowParseException("malformed numeric field: " + line);
        }
    }
}
