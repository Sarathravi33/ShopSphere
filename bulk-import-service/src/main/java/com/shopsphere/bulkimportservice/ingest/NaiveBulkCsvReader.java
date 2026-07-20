package com.shopsphere.bulkimportservice.ingest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The deliberately-bad "before" version of bulk CSV ingestion — {@link
 * Files#readAllLines} materializes every line of the file as a {@code List<String>}
 * simultaneously in heap before a single row is parsed, and the parsed {@link
 * BulkProductRow} list is held in full again on top of that. Memory use is O(file
 * size), not O(batch size); a large enough file reliably throws {@link
 * OutOfMemoryError} regardless of available heap. Exists only to reproduce that
 * failure mode (see {@code NaiveVsStreamingImportOomTest}) — never wired to an HTTP
 * endpoint, since exposing a guaranteed-OOM code path in a running service would be a
 * genuine self-inflicted denial of service, not a demonstration. See docs/adr/0024.
 */
public final class NaiveBulkCsvReader {

    private NaiveBulkCsvReader() {
    }

    public static List<BulkProductRow> readAll(Path csvPath) throws IOException {
        List<String> lines = Files.readAllLines(csvPath);
        List<BulkProductRow> rows = new ArrayList<>(lines.size());
        for (int i = 1; i < lines.size(); i++) { // line 0 is the header
            String line = lines.get(i);
            if (line.isBlank()) {
                continue;
            }
            try {
                rows.add(BulkCsvLineParser.parse(line));
            } catch (CsvRowParseException ignored) {
                // Not tracked here — this reader is a failure-mode reproduction only,
                // not a production path with real observability needs.
            }
        }
        return rows;
    }
}
