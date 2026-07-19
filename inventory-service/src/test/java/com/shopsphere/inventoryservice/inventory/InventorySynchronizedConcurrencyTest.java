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
 * Step 2 of the Phase 3 exercise, told as two contrasting tests:
 * {@code synchronizedFixesTheRaceWithinOneInstance} passes, then
 * {@code synchronizedDoesNotFixTheRaceAcrossTwoInstances} shows the exact same fix
 * failing the moment a second {@link InventoryService} instance is involved — the
 * "red herring" the plan's senior-assessment bar asks about. See
 * docs/adr/0009-inventory-concurrency-control.md.
 */
@SpringBootTest
class InventorySynchronizedConcurrencyTest {

    private static final int INITIAL_QUANTITY = 10;
    private static final int QUANTITY_PER_REQUEST = 2;
    private static final int CONCURRENT_REQUESTS = 10;

    @Autowired
    private InventoryItemRepository repository;

    /** The bean Spring manages — used as "instance A" in the cross-instance test. */
    @Autowired
    private InventoryService managedInstance;

    private String sku;

    @BeforeEach
    void seedInventory() {
        sku = "SKU-SYNC-" + System.nanoTime();
        managedInstance.create(sku, INITIAL_QUANTITY);
    }

    @AfterEach
    void cleanup() {
        repository.findBySku(sku).ifPresent(repository::delete);
    }

    @Test
    void synchronizedFixesTheRaceWithinOneInstance() throws Exception {
        long successCount = fireConcurrentDecrements(managedInstance, managedInstance);

        // All 10 requests funnel through the same instance's synchronized block, so
        // they're fully serialized — exactly 5 can succeed (5 x 2 = 10 available).
        assertThat(successCount).isEqualTo(INITIAL_QUANTITY / QUANTITY_PER_REQUEST);
        assertThat(repository.findBySku(sku).orElseThrow().getAvailableQuantity()).isZero();
    }

    @Test
    void synchronizedDoesNotFixTheRaceAcrossTwoInstances() throws Exception {
        // A second, independently-constructed InventoryService — standing in for a
        // second deployed copy of this service in a real multi-instance rollout. It
        // shares the same repository (same database row) but has its own, separate
        // `instanceLock` object, so it cannot serialize against managedInstance's lock.
        InventoryService secondInstance = new InventoryService(repository);

        long successCount = fireConcurrentDecrements(managedInstance, secondInstance);

        // Half the requests go through each instance's own (independent) synchronized
        // block. Each instance individually serializes its own 5 requests correctly,
        // but the two instances race against each other on the same row — more than
        // 5 total succeed.
        assertThat(successCount).isGreaterThan(INITIAL_QUANTITY / QUANTITY_PER_REQUEST);
    }

    /**
     * Fires {@link #CONCURRENT_REQUESTS} decrements, alternating between the two
     * given {@link InventoryService} references (pass the same reference twice for a
     * single-instance run).
     */
    private long fireConcurrentDecrements(InventoryService instanceA, InventoryService instanceB) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<DecrementResult>> futures = new ArrayList<>();

        for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
            InventoryService target = (i % 2 == 0) ? instanceA : instanceB;
            futures.add(executor.submit(() -> {
                startLatch.await();
                return target.decrementSynchronizedInProcess(sku, QUANTITY_PER_REQUEST);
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
        return successCount;
    }
}
