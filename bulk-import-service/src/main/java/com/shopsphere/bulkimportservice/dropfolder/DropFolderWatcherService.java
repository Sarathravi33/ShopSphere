package com.shopsphere.bulkimportservice.dropfolder;

import com.shopsphere.bulkimportservice.ingest.BulkProductImportService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.concurrent.TimeUnit;

/**
 * Hands-off ingestion: a merchant (or another system) drops a CSV file into {@code
 * incoming-dir} and it's picked up and imported with no HTTP call needed. Uses {@link
 * WatchService} (NIO's directory-change notification API) instead of a polling loop
 * over {@link Files#list}, and {@link FileChannel#transferTo} (channel-to-channel, OS
 * page cache or true zero-copy on many platforms) instead of a blocking {@code
 * java.io} stream copy for the incoming → processing move — see docs/adr/0024.
 *
 * <p>Runs its blocking {@link WatchService#poll(long, TimeUnit)} loop on its own
 * daemon thread, started in {@link PostConstruct} and stopped in {@link
 * PreDestroy} — {@code WatchService} has no non-blocking API, so it can't run on a
 * request thread or a shared scheduler without dedicating one thread to it regardless.
 */
@Component
public class DropFolderWatcherService {

    private static final Logger log = LoggerFactory.getLogger(DropFolderWatcherService.class);
    private static final int STABILITY_CHECK_INTERVAL_MS = 100;
    private static final int STABILITY_MAX_CHECKS = 50; // 5s max wait for a file to stop growing

    private final Path incomingDir;
    private final Path processingDir;
    private final long pollTimeoutMs;
    private final BulkProductImportService importService;
    private volatile boolean running = true;
    private Thread watcherThread;

    public DropFolderWatcherService(
            BulkProductImportService importService,
            @Value("${bulk-import.drop-folder.incoming-dir:./bulk-import-dropfolder/incoming}") String incomingDir,
            @Value("${bulk-import.drop-folder.processing-dir:./bulk-import-dropfolder/processing}") String processingDir,
            @Value("${bulk-import.drop-folder.poll-timeout-ms:500}") long pollTimeoutMs
    ) throws IOException {
        this.importService = importService;
        this.incomingDir = Paths.get(incomingDir);
        this.processingDir = Paths.get(processingDir);
        this.pollTimeoutMs = pollTimeoutMs;
        Files.createDirectories(this.incomingDir);
        Files.createDirectories(this.processingDir);
    }

    @PostConstruct
    void start() {
        watcherThread = new Thread(this::watchLoop, "drop-folder-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        log.info("Drop-folder watcher started on {}", incomingDir.toAbsolutePath());
    }

    @PreDestroy
    void stop() {
        running = false;
        if (watcherThread != null) {
            watcherThread.interrupt();
        }
    }

    private void watchLoop() {
        try (WatchService watchService = FileSystems.getDefault().newWatchService()) {
            incomingDir.register(watchService, StandardWatchEventKinds.ENTRY_CREATE);
            while (running) {
                WatchKey key = watchService.poll(pollTimeoutMs, TimeUnit.MILLISECONDS);
                if (key == null) {
                    continue;
                }
                for (WatchEvent<?> event : key.pollEvents()) {
                    if (event.kind() == StandardWatchEventKinds.ENTRY_CREATE) {
                        Path fileName = (Path) event.context();
                        handleNewFile(incomingDir.resolve(fileName));
                    }
                }
                if (!key.reset()) {
                    break;
                }
            }
        } catch (IOException e) {
            log.error("Drop-folder watcher failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void handleNewFile(Path incomingFile) {
        if (!waitUntilSizeStable(incomingFile)) {
            log.warn("Dropped file {} never stabilized (still being written after {} checks) — skipping this round, will retry on the next event", incomingFile, STABILITY_MAX_CHECKS);
            return;
        }
        Path target = processingDir.resolve(incomingFile.getFileName());
        try (FileChannel in = FileChannel.open(incomingFile, StandardOpenOption.READ);
             FileChannel out = FileChannel.open(target, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            in.transferTo(0, in.size(), out);
        } catch (IOException e) {
            log.error("Failed to move dropped file {} into processing", incomingFile, e);
            return;
        }
        try {
            Files.deleteIfExists(incomingFile);
        } catch (IOException e) {
            log.warn("Moved {} but could not delete the original from incoming", incomingFile, e);
        }

        try {
            var stats = importService.importStreaming(target, incomingFile.getFileName().toString());
            log.info("Drop-folder ingested {}: {}", incomingFile.getFileName(), stats);
        } catch (IOException e) {
            log.error("Failed to import dropped file {}", target, e);
        }
    }

    /**
     * {@code ENTRY_CREATE} fires the instant the file's directory entry appears — not
     * once the writer has finished flushing its content. Genuinely reproduced live
     * (docs/adr/0024): dropping a file via a shell redirect raced this watcher and it
     * copied a file that, at that exact instant, still had zero bytes written. Polling
     * the file size until two consecutive checks agree is the standard fix short of
     * requiring every producer to write-elsewhere-then-atomically-rename into this
     * directory (the more robust convention, but one this service can't enforce on
     * whatever drops a file here).
     */
    private static boolean waitUntilSizeStable(Path file) {
        try {
            long previousSize = -1;
            for (int i = 0; i < STABILITY_MAX_CHECKS; i++) {
                long currentSize = Files.size(file);
                if (currentSize == previousSize) {
                    return true;
                }
                previousSize = currentSize;
                Thread.sleep(STABILITY_CHECK_INTERVAL_MS);
            }
            return false;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }
}
