package com.shopsphere.bulkimportservice.export;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Random;

/**
 * Compares plain sequential buffered writes against {@link MappedByteBuffer}
 * memory-mapped writes, under both a genuinely sequential write pattern and a
 * genuinely random-access one, so the comparison actually answers "when does
 * memory-mapping win" rather than asserting it — see docs/adr/0025. Each record is a
 * fixed {@value #RECORD_SIZE_BYTES} bytes so every write pattern can compute an exact
 * byte offset for any record index without a lookup table.
 */
@Component
public class OrderHistoryExportService {

    private static final int RECORD_SIZE_BYTES = 64;

    private final Path outputDir;

    public OrderHistoryExportService(@Value("${bulk-import.export.output-dir:./bulk-import-dropfolder/exports}") String outputDir) throws IOException {
        this.outputDir = Paths.get(outputDir);
        Files.createDirectories(this.outputDir);
    }

    public ExportBenchmarkResult writeSequentialBuffered(int rowCount) throws IOException {
        Path file = outputDir.resolve("sequential-buffered-" + rowCount + "-" + System.nanoTime() + ".dat");
        long start = System.nanoTime();
        try (var out = new BufferedOutputStream(Files.newOutputStream(file,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            ByteBuffer buf = ByteBuffer.allocate(RECORD_SIZE_BYTES);
            for (int i = 0; i < rowCount; i++) {
                writeRecord(buf, i);
                out.write(buf.array());
            }
        }
        return new ExportBenchmarkResult("SEQUENTIAL", "BUFFERED_STREAM", rowCount, elapsedMillis(start));
    }

    public ExportBenchmarkResult writeSequentialMemoryMapped(int rowCount) throws IOException {
        // A unique filename per call, not just per rowCount: on Windows, FileChannel.open
        // with TRUNCATE_EXISTING fails with "operation cannot be performed on a file with
        // a user-mapped section open" if a MappedByteBuffer from an earlier call against
        // the SAME path hasn't yet been garbage-collected — standard Java has no explicit
        // unmap() API. Genuinely hit this reusing "sequential-mmap-<rowCount>.dat" across
        // repeated live calls; see docs/adr/0025.
        Path file = outputDir.resolve("sequential-mmap-" + rowCount + "-" + System.nanoTime() + ".dat");
        long fileSize = (long) rowCount * RECORD_SIZE_BYTES;
        long start = System.nanoTime();
        try (FileChannel channel = FileChannel.open(file,
                StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            MappedByteBuffer mapped = channel.map(FileChannel.MapMode.READ_WRITE, 0, fileSize);
            for (int i = 0; i < rowCount; i++) {
                mapped.position(i * RECORD_SIZE_BYTES);
                writeRecord(mapped, i);
            }
            mapped.force();
        }
        return new ExportBenchmarkResult("SEQUENTIAL", "MEMORY_MAPPED", rowCount, elapsedMillis(start));
    }

    public ExportBenchmarkResult writeRandomAccessFile(int rowCount) throws IOException {
        Path file = outputDir.resolve("random-raf-" + rowCount + "-" + System.nanoTime() + ".dat");
        int[] order = shuffledIndices(rowCount);
        long start = System.nanoTime();
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw")) {
            raf.setLength((long) rowCount * RECORD_SIZE_BYTES);
            ByteBuffer buf = ByteBuffer.allocate(RECORD_SIZE_BYTES);
            for (int i : order) {
                writeRecord(buf, i);
                raf.seek((long) i * RECORD_SIZE_BYTES);
                raf.write(buf.array());
            }
        }
        return new ExportBenchmarkResult("RANDOM_ACCESS", "RANDOM_ACCESS_FILE", rowCount, elapsedMillis(start));
    }

    public ExportBenchmarkResult writeRandomAccessMemoryMapped(int rowCount) throws IOException {
        // Unique filename per call — same reasoning as writeSequentialMemoryMapped above.
        Path file = outputDir.resolve("random-mmap-" + rowCount + "-" + System.nanoTime() + ".dat");
        long fileSize = (long) rowCount * RECORD_SIZE_BYTES;
        int[] order = shuffledIndices(rowCount);
        long start = System.nanoTime();
        try (FileChannel channel = FileChannel.open(file,
                StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            MappedByteBuffer mapped = channel.map(FileChannel.MapMode.READ_WRITE, 0, fileSize);
            for (int i : order) {
                mapped.position(i * RECORD_SIZE_BYTES);
                writeRecord(mapped, i);
            }
            mapped.force();
        }
        return new ExportBenchmarkResult("RANDOM_ACCESS", "MEMORY_MAPPED", rowCount, elapsedMillis(start));
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static void writeRecord(ByteBuffer buf, int orderIndex) {
        buf.clear();
        buf.putLong(orderIndex);
        buf.putDouble(orderIndex * 19.99);
        buf.putLong(System.currentTimeMillis());
    }

    /** Fisher-Yates with a fixed seed — the point is a genuinely non-sequential access pattern, reproducible run to run so benchmark numbers are comparable. */
    private static int[] shuffledIndices(int n) {
        int[] arr = new int[n];
        for (int i = 0; i < n; i++) {
            arr[i] = i;
        }
        Random random = new Random(42);
        for (int i = n - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int tmp = arr[i];
            arr[i] = arr[j];
            arr[j] = tmp;
        }
        return arr;
    }
}
