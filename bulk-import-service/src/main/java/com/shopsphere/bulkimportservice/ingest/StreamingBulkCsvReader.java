package com.shopsphere.bulkimportservice.ingest;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The bounded-memory replacement for {@link NaiveBulkCsvReader}: a single {@link
 * BufferedReader} reads the file one line at a time (never more than one line resident
 * at once), accumulating rows into fixed-size batches that are handed off to a
 * separate writer thread through a bounded {@link ArrayBlockingQueue}. Memory use is
 * O(queueCapacity × batchSize), independent of file size — a 100-row file and a
 * 100-million-row file both hold the same bounded amount of data in heap at any
 * instant.
 *
 * <p>The bound is what makes this genuinely <b>backpressured</b>, not just
 * "streamed": {@link BlockingQueue#put} on a full queue blocks the reader thread until
 * the writer thread drains a slot — a slow downstream sink (a slow database, in
 * production) directly throttles how fast this reader consumes the file, rather than
 * letting unconsumed batches pile up unboundedly in heap while the writer falls
 * behind. See docs/adr/0024.
 */
public final class StreamingBulkCsvReader {

    private StreamingBulkCsvReader() {
    }

    @FunctionalInterface
    public interface QueueSizeObserver {
        void onQueueSize(int currentSize);
    }

    public static ImportStats streamAll(
            Path csvPath,
            int batchSize,
            int queueCapacity,
            Consumer<List<BulkProductRow>> batchSink,
            QueueSizeObserver queueSizeObserver
    ) throws IOException {
        long start = System.nanoTime();
        BlockingQueue<Optional<List<BulkProductRow>>> queue = new ArrayBlockingQueue<>(queueCapacity);
        AtomicLong rowsRead = new AtomicLong();
        AtomicLong rowsImported = new AtomicLong();
        AtomicLong rowsSkipped = new AtomicLong();

        Thread writerThread = new Thread(() -> {
            try {
                while (true) {
                    Optional<List<BulkProductRow>> item = queue.take();
                    if (item.isEmpty()) {
                        break;
                    }
                    batchSink.accept(item.get());
                    rowsImported.addAndGet(item.get().size());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "bulk-import-writer");
        writerThread.start();

        try (BufferedReader reader = Files.newBufferedReader(csvPath)) {
            reader.readLine(); // header
            String line;
            List<BulkProductRow> batch = new ArrayList<>(batchSize);
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                rowsRead.incrementAndGet();
                try {
                    batch.add(BulkCsvLineParser.parse(line));
                } catch (CsvRowParseException e) {
                    rowsSkipped.incrementAndGet();
                    continue;
                }
                if (batch.size() >= batchSize) {
                    queue.put(Optional.of(batch)); // blocks here if the writer is behind — the actual backpressure point
                    if (queueSizeObserver != null) {
                        queueSizeObserver.onQueueSize(queue.size());
                    }
                    batch = new ArrayList<>(batchSize);
                }
            }
            if (!batch.isEmpty()) {
                queue.put(Optional.of(batch));
            }
            queue.put(Optional.empty()); // end-of-stream sentinel
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while streaming CSV", e);
        }

        try {
            writerThread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
        return new ImportStats(rowsRead.get(), rowsImported.get(), rowsSkipped.get(), elapsedMillis);
    }
}
