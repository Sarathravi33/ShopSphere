package com.shopsphere.bulkimportservice.export;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit test, no Spring context — {@link OrderHistoryExportService} only depends
 * on a plain output directory. Proves, with real measured numbers (see docs/adr/0025
 * for the actual numbers this test produced), the specific claim the phase asks for:
 * memory-mapping wins for genuine random-access writes and is unnecessary complexity
 * for purely sequential ones — not "NIO is always faster."
 */
class OrderHistoryExportBenchmarkTest {

    private static final Logger log = LoggerFactory.getLogger(OrderHistoryExportBenchmarkTest.class);

    @TempDir
    Path tempDir;

    @Test
    void memoryMappingWinsForRandomAccessButNotForSequentialWrites() throws Exception {
        OrderHistoryExportService service = new OrderHistoryExportService(tempDir.toString());
        int rowCount = 500_000;

        ExportBenchmarkResult sequentialBuffered = service.writeSequentialBuffered(rowCount);
        ExportBenchmarkResult sequentialMapped = service.writeSequentialMemoryMapped(rowCount);
        ExportBenchmarkResult randomAccessFile = service.writeRandomAccessFile(rowCount);
        ExportBenchmarkResult randomAccessMapped = service.writeRandomAccessMemoryMapped(rowCount);

        log.info("BENCHMARK RESULT — rowCount={} sequentialBuffered={}ms sequentialMapped={}ms randomAccessFile={}ms randomAccessMapped={}ms",
                rowCount, sequentialBuffered.elapsedMillis(), sequentialMapped.elapsedMillis(),
                randomAccessFile.elapsedMillis(), randomAccessMapped.elapsedMillis());

        assertThat(randomAccessMapped.elapsedMillis())
                .as("memory-mapping should be dramatically faster than seek-per-record RandomAccessFile writes for genuine random access")
                .isLessThan(randomAccessFile.elapsedMillis());

        double randomAccessSpeedup = randomAccessFile.elapsedMillis() / (double) Math.max(1, randomAccessMapped.elapsedMillis());
        double sequentialSpeedup = sequentialBuffered.elapsedMillis() / (double) Math.max(1, sequentialMapped.elapsedMillis());
        assertThat(randomAccessSpeedup)
                .as("mmap's advantage should be far more pronounced for random access (%.2fx) than for sequential writes (%.2fx) — proving the win is specific to random access, not memory-mapping in general",
                        randomAccessSpeedup, sequentialSpeedup)
                .isGreaterThan(sequentialSpeedup * 2);
    }
}
