package com.shopsphere.bulkimportservice.ingest;

/** A single CSV line doesn't parse into a valid {@link BulkProductRow} — skipped, not fatal to the whole import. */
public class CsvRowParseException extends RuntimeException {
    public CsvRowParseException(String message) {
        super(message);
    }
}
