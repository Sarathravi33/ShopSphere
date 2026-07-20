package com.shopsphere.bulkimportservice.dropfolder;

import com.shopsphere.bulkimportservice.ingest.StagedProductRow;
import com.shopsphere.bulkimportservice.ingest.StagedProductRowRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the real, end-to-end drop-folder path: a file physically written into {@code
 * incoming-dir} is picked up by {@link DropFolderWatcherService}'s real {@code
 * WatchService}, moved via a real {@code FileChannel} transfer into {@code
 * processing-dir}, and imported — no HTTP call involved anywhere in this test.
 */
@SpringBootTest
class DropFolderWatcherServiceTest {

    private static final String FILE_NAME = "drop-folder-test.csv";

    @Value("${bulk-import.drop-folder.incoming-dir}")
    private String incomingDir;

    @Value("${bulk-import.drop-folder.processing-dir}")
    private String processingDir;

    @Autowired
    private StagedProductRowRepository repository;

    @Test
    void aFileDroppedIntoIncomingIsMovedToProcessingAndImported() throws Exception {
        String csv = "sku,name,category,price,stockQuantity\nSKU-DROP-1,Drop Folder Test Product,electronics,14.99,7\n";
        Path incomingFile = Paths.get(incomingDir).resolve(FILE_NAME);
        Files.writeString(incomingFile, csv, StandardCharsets.UTF_8);

        Path processedFile = Paths.get(processingDir).resolve(FILE_NAME);
        boolean moved = waitUntil(() -> Files.exists(processedFile), 10, TimeUnit.SECONDS);
        assertThat(moved).as("dropped file should be moved into processing-dir").isTrue();
        assertThat(Files.exists(incomingFile)).as("original should no longer be in incoming-dir").isFalse();

        boolean imported = waitUntil(() -> !stagedRows().isEmpty(), 10, TimeUnit.SECONDS);
        assertThat(imported).as("dropped file's rows should be imported").isTrue();
        assertThat(stagedRows()).extracting(StagedProductRow::getSku).containsExactly("SKU-DROP-1");
    }

    private List<StagedProductRow> stagedRows() {
        return repository.findAll().stream().filter(r -> FILE_NAME.equals(r.getSourceFile())).toList();
    }

    private static boolean waitUntil(java.util.function.BooleanSupplier condition, long timeout, TimeUnit unit) throws InterruptedException {
        long deadline = System.currentTimeMillis() + unit.toMillis(timeout);
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(100);
        }
        return condition.getAsBoolean();
    }

    @AfterEach
    void cleanUp() throws Exception {
        stagedRows().forEach(repository::delete);
        Files.deleteIfExists(Paths.get(incomingDir).resolve(FILE_NAME));
        Files.deleteIfExists(Paths.get(processingDir).resolve(FILE_NAME));
    }
}
