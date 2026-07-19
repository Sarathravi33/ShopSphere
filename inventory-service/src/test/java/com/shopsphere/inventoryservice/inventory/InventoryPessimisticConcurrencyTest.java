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
 * Step 3 (the real fix) of the Phase 3 exercise. Unlike
 * {@link InventorySynchronizedConcurrencyTest}, there is no "second instance" variant
 * here: {@link InventoryService#decrementPessimistic} holds no JVM-local state at all
 * — the lock lives in Postgres, on the row itself — so there is nothing for a second
 * {@code InventoryService} object to fail to share. N concurrent threads through the
 * one Spring-managed (and therefore correctly {@code @Transactional}-proxied) bean is
 * already the complete proof. See docs/adr/0009-inventory-concurrency-control.md.
 */
@SpringBootTest
class InventoryPessimisticConcurrencyTest {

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
        sku = "SKU-PESSIMISTIC-" + System.nanoTime();
        inventoryService.create(sku, INITIAL_QUANTITY);
    }

    @AfterEach
    void cleanup() {
        repository.findBySku(sku).ifPresent(repository::delete);
    }

    @Test
    void concurrentPessimisticDecrementsNeverOversell() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<DecrementResult>> futures = new ArrayList<>();

        for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
            futures.add(executor.submit(() -> {
                startLatch.await();
                return inventoryService.decrementPessimistic(sku, QUANTITY_PER_REQUEST);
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

        // Every one of the other 5 requests correctly blocks on the row lock until
        // the holder commits, then re-reads the now-updated quantity — exactly 5
        // succeed, 5 correctly see insufficient stock. No lost updates, no overselling.
        assertThat(successCount).isEqualTo(INITIAL_QUANTITY / QUANTITY_PER_REQUEST);
        assertThat(repository.findBySku(sku).orElseThrow().getAvailableQuantity()).isZero();
    }
}
