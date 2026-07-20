package com.shopsphere.bulkimportservice.ingest;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reproduces, for real, the exact failure mode docs/adr/0024 exists to fix: {@link
 * NaiveBulkCsvReader#readAll} genuinely throws {@link OutOfMemoryError} on a large
 * enough file under a constrained heap, while {@link StreamingBulkCsvReader#streamAll}
 * processes the identical file successfully under the identical constrained heap.
 *
 * <p>Both readers are exercised in their own forked {@code java -Xmx128m} subprocess
 * (not in-process) — a constrained heap this small might not even survive a Maven
 * Surefire JVM's own baseline footprint if applied to the whole test run, and the
 * readers are deliberately framework-free specifically so this fork is possible
 * without booting a Spring context inside 128MB.
 */
class NaiveVsStreamingImportOomTest {

    private static final int ROW_COUNT = 2_000_000;
    private static Path largeCsv;

    @TempDir
    static Path tempDir;

    @BeforeAll
    static void generateLargeCsv() throws IOException {
        largeCsv = tempDir.resolve("large-bulk-upload.csv");
        try (BufferedWriter writer = Files.newBufferedWriter(largeCsv, StandardCharsets.UTF_8)) {
            writer.write("sku,name,category,price,stockQuantity\n");
            for (int i = 0; i < ROW_COUNT; i++) {
                writer.write("SKU-" + i + ",Product Name For Bulk Upload Row Number " + i + ",ELECTRONICS,19.99,42\n");
            }
        }
        assertThat(Files.size(largeCsv)).as("generated CSV should be a genuinely large file").isGreaterThan(100_000_000L);
    }

    @Test
    void naiveReaderThrowsOutOfMemoryErrorOnALargeFileUnderAConstrainedHeap() throws Exception {
        ForkResult result = runForked("naive");
        assertThat(result.exitCode).as("naive reader should crash, not exit cleanly").isNotZero();
        assertThat(result.stderr).as("failure should genuinely be OutOfMemoryError, not something else").contains("OutOfMemoryError");
    }

    @Test
    void streamingReaderSucceedsOnTheIdenticalFileUnderTheIdenticalConstrainedHeap() throws Exception {
        ForkResult result = runForked("streaming");
        assertThat(result.exitCode).as("streaming reader must not OOM on the same file/heap the naive reader failed on").isZero();
        assertThat(result.stdout).contains("STREAMING_OK rows=" + ROW_COUNT);
    }

    private ForkResult runForked(String mode) throws IOException, InterruptedException {
        String javaBin = System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "java";
        String classpath = System.getProperty("java.class.path");
        ProcessBuilder pb = new ProcessBuilder(
                javaBin, "-Xmx128m", "-cp", classpath,
                OomReproDriver.class.getName(), mode, largeCsv.toAbsolutePath().toString()
        );
        Process process = pb.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        assertThat(finished).as("forked process should not hang").isTrue();
        return new ForkResult(process.exitValue(), stdout, stderr);
    }

    @AfterAll
    static void cleanup() throws IOException {
        Files.deleteIfExists(largeCsv);
    }

    private record ForkResult(int exitCode, String stdout, String stderr) {
    }
}
