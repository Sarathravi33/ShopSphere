package com.shopsphere.inventoryservice.inventory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Step 3's documented alternative: {@code @Version}-based optimistic locking. Never
 * oversells (proven below) — but without caller-side retry, true concurrent
 * contention on one row lets only the very first committer through, since every
 * other thread already read the same stale version before any of them wrote. This is
 * the concrete trade-off against {@link InventoryPessimisticConcurrencyTest}'s
 * approach, which needs no retry logic and serves all 5 legitimately satisfiable
 * requests. See docs/adr/0009-inventory-concurrency-control.md.
 */
@SpringBootTest
class InventoryOptimisticLockingTest {

    private static final int INITIAL_QUANTITY = 10;
    private static final int QUANTITY_PER_REQUEST = 2;
    private static final int CONCURRENT_REQUESTS = 10;

    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private InventoryItemRepository repository;

    private String sku;

    @BeforeEach
    void seedInventory() {
        sku = "SKU-OPTIMISTIC-" + System.nanoTime();
        inventoryService.create(sku, INITIAL_QUANTITY);
    }

    @AfterEach
    void cleanup() {
        repository.findBySku(sku).ifPresent(repository::delete);
    }

    @Test
    void withoutRetryOnlyTheFirstCommitterSucceedsUnderTrueConcurrency() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<DecrementResult>> futures = new ArrayList<>();

        for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
            futures.add(executor.submit(() -> {
                startLatch.await();
                try {
                    return inventoryService.decrementOptimistic(sku, QUANTITY_PER_REQUEST);
                } catch (ObjectOptimisticLockingFailureException versionConflict) {
                    return null; // conflict — the caller would retry in production; this test doesn't
                }
            }));
        }
        startLatch.countDown();

        long successCount = 0;
        long conflictCount = 0;
        for (Future<DecrementResult> future : futures) {
            DecrementResult result = future.get();
            if (result instanceof DecrementResult.Success) {
                successCount++;
            } else if (result == null) {
                conflictCount++;
            }
        }
        executor.shutdown();

        // All 10 threads read version=0 before any of them commits (same artificial
        // delay as the naive/synchronized paths). Only the first to commit succeeds;
        // every other thread's UPDATE ... WHERE version = 0 matches zero rows once the
        // first commit bumps the version, so Hibernate raises a conflict for all of them.
        assertThat(successCount).isEqualTo(1);
        assertThat(conflictCount).isEqualTo(CONCURRENT_REQUESTS - 1);
        assertThat(repository.findBySku(sku).orElseThrow().getAvailableQuantity()).isEqualTo(INITIAL_QUANTITY - QUANTITY_PER_REQUEST);
    }

    @Test
    void withRetryEventuallyServesAllSatisfiableRequests() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<DecrementResult>> futures = new ArrayList<>();

        for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
            futures.add(executor.submit(() -> {
                startLatch.await();
                return decrementWithRetry(sku, QUANTITY_PER_REQUEST, 20);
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

        // With enough retries, optimistic locking converges to the same correct
        // outcome as the pessimistic path — at the cost of every caller needing this
        // retry loop, versus the pessimistic path needing none.
        assertThat(successCount).isEqualTo(INITIAL_QUANTITY / QUANTITY_PER_REQUEST);
        assertThat(repository.findBySku(sku).orElseThrow().getAvailableQuantity()).isZero();
    }

    private DecrementResult decrementWithRetry(String sku, int quantity, int maxAttempts) {
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return inventoryService.decrementOptimistic(sku, quantity);
            } catch (ObjectOptimisticLockingFailureException versionConflict) {
                // retry with the freshest version on the next attempt
            }
        }
        throw new IllegalStateException("Gave up retrying decrementOptimistic for " + sku + " after " + maxAttempts + " attempts");
    }
}
