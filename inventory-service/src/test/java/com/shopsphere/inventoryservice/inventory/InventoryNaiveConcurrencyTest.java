package com.shopsphere.inventoryservice.inventory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reproduces the stock-decrement race: step 1 of the Phase 3 exercise. Runs against
 * the real native Postgres inventory_db (no Testcontainers in this project, see
 * scripts.md) — deliberately NOT {@code @Transactional}, since wrapping the whole test
 * in one transaction would serialize everything through a single connection and
 * defeat the point of testing real concurrent access. Cleans up its own seeded row in
 * {@code @AfterEach} instead.
 */
@SpringBootTest
class InventoryNaiveConcurrencyTest {

    private static final int INITIAL_QUANTITY = 10;
    private static final int QUANTITY_PER_REQUEST = 2;
    private static final int CONCURRENT_REQUESTS = 10; // 10 x 2 = 20 requested, only 10 available

    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private InventoryItemRepository repository;

    private String sku;

    @BeforeEach
    void seedInventory() {
        sku = "SKU-NAIVE-" + System.nanoTime();
        inventoryService.create(sku, INITIAL_QUANTITY);
    }

    @AfterEach
    void cleanup() {
        repository.findBySku(sku).ifPresent(repository::delete);
    }

    @Test
    void concurrentNaiveDecrementsOversell() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<DecrementResult>> futures = new ArrayList<>();

        for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
            futures.add(executor.submit(() -> {
                startLatch.await();
                return inventoryService.decrementNaive(sku, QUANTITY_PER_REQUEST);
            }));
        }
        startLatch.countDown();

        long successCount = 0;
        for (Future<DecrementResult> future : futures) {
            if (future.get() instanceof DecrementResult.Success) {
                successCount++;
            }
        }
        executor.shutdown();

        // Correct behavior allows at most 5 successes (5 x 2 = 10, the total available).
        // The naive read-check-sleep-write sequence has no protection at all, so every
        // thread reads "10 available" before any of them writes back a lower number —
        // all 10 requests pass the check and "succeed."
        assertThat(successCount).isGreaterThan(INITIAL_QUANTITY / QUANTITY_PER_REQUEST);
    }
}
