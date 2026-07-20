package com.shopsphere.bulkimportservice.ingest;

/** Outcome of one CSV import run — real numbers, not a bare "done". */
public record ImportStats(long rowsRead, long rowsImported, long rowsSkipped, long elapsedMillis) {
}
