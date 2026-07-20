package com.shopsphere.bulkimportservice.ingest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * The real, production-facing import path — always {@link StreamingBulkCsvReader},
 * never {@link NaiveBulkCsvReader}. Each batch handed off by the reader is persisted
 * as a real JDBC batch insert (see {@code hibernate.jdbc.batch_size} in
 * bulk-import-service.yml), not one round-trip per row.
 */
@Service
public class BulkProductImportService {

    private final StagedProductRowRepository repository;
    private final int batchSize;
    private final int queueCapacity;

    public BulkProductImportService(
            StagedProductRowRepository repository,
            @Value("${bulk-import.streaming.batch-size:500}") int batchSize,
            @Value("${bulk-import.streaming.queue-capacity:4}") int queueCapacity
    ) {
        this.repository = repository;
        this.batchSize = batchSize;
        this.queueCapacity = queueCapacity;
    }

    public ImportStats importStreaming(Path csvPath, String sourceFileName) throws IOException {
        return StreamingBulkCsvReader.streamAll(
                csvPath,
                batchSize,
                queueCapacity,
                batch -> repository.saveAll(toEntities(batch, sourceFileName)),
                null
        );
    }

    private List<StagedProductRow> toEntities(List<BulkProductRow> rows, String sourceFileName) {
        return rows.stream()
                .map(r -> new StagedProductRow(r.sku(), r.name(), r.category(), r.price(), r.stockQuantity(), sourceFileName))
                .toList();
    }
}
