package com.shopsphere.bulkimportservice.ingest;

import java.nio.file.Path;
import java.util.List;

/**
 * Tiny, framework-free entry point launched in its own forked, heap-constrained JVM by
 * {@code NaiveVsStreamingImportOomTest} — deliberately has no Spring dependency at all,
 * since a genuinely small heap (the whole point of the reproduction) may not even be
 * enough to boot a Spring context, and that's not what's under test here anyway.
 */
public final class OomReproDriver {

    private OomReproDriver() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        Path csvPath = Path.of(args[1]);
        if ("naive".equals(mode)) {
            List<BulkProductRow> rows = NaiveBulkCsvReader.readAll(csvPath);
            System.out.println("NAIVE_OK rows=" + rows.size());
        } else {
            ImportStats stats = StreamingBulkCsvReader.streamAll(csvPath, 500, 4, batch -> { }, null);
            System.out.println("STREAMING_OK rows=" + stats.rowsImported());
        }
    }
}
