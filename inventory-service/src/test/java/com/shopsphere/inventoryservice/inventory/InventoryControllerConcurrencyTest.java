package com.shopsphere.inventoryservice.inventory;

import com.shopsphere.inventoryservice.inventory.dto.DecrementRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the exact request-path invariant {@code InventoryControllerTest}'s own
 * javadoc says is NOT covered there (MockMvc can't exercise real concurrency) — and
 * specifically proves it across two service instances, which is the case that
 * matters: {@link SkuAdmissionGate}'s per-SKU lock is JVM-local (a {@code
 * ConcurrentHashMap} of {@code ReentrantLock}s owned by one instance), so it fully
 * masks a wrong-method regression within a single instance but does nothing to
 * prevent one across a real multi-instance deployment. This is what genuinely caught
 * the regression documented in docs/engineering-practices/debugging-playbook.md — a
 * single-instance version of this same test passed even with the bug present.
 *
 * <p>Calls {@link InventoryController#decrement} itself (not a hardcoded "correct"
 * method) via two controller instances with independent {@link SkuAdmissionGate}s —
 * standing in for two deployed copies of this service, each with its own JVM-local
 * gate. Both share the same Spring-managed {@link InventoryService} bean rather than
 * a bare {@code new InventoryService(repository)}: {@code decrementPessimistic} is
 * {@code @Transactional}, and that annotation only takes effect through Spring's own
 * proxy around the managed bean — a manually-constructed instance has no transactional
 * proxy at all, so its pessimistic-lock query would fail immediately with "no
 * transaction in progress" (a real, first-hand-hit distinction from
 * {@code InventorySynchronizedConcurrencyTest}'s cross-instance pattern, whose method
 * under test, {@code decrementSynchronizedInProcess}, deliberately isn't
 * transactional). Two independent gates around the one real transactional service
 * still proves the actual invariant docs/adr/0010 states: safety comes from the DB
 * row lock, not the gate, so two gates must not be able to race each other on the
 * database.
 */
@SpringBootTest
class InventoryControllerConcurrencyTest {

    private static final int INITIAL_QUANTITY = 10;
    private static final int QUANTITY_PER_REQUEST = 2;
    private static final int CONCURRENT_REQUESTS = 10;
    private static final long GATE_TIMEOUT_MILLIS = 2000;

    @Autowired
    private InventoryItemRepository repository;

    @Autowired
    private InventoryService managedService;

    private String sku;

    @BeforeEach
    void seedInventory() {
        sku = "SKU-CTRL-CONCURRENCY-" + System.nanoTime();
        managedService.create(sku, INITIAL_QUANTITY);
    }

    @AfterEach
    void cleanup() {
        repository.findBySku(sku).ifPresent(repository::delete);
    }

    @Test
    void theRealControllerPathNeverOversellsAcrossTwoInstances() throws Exception {
        // Two controllers, two independent gates, the SAME real (transactional-proxied)
        // service bean — standing in for two deployed copies of this service, each
        // with its own JVM-local SkuAdmissionGate but talking to the one real database
        // row. See the class javadoc for why a bare `new InventoryService(repository)`
        // can't stand in for "instance B" here the way it does in
        // InventorySynchronizedConcurrencyTest.
        InventoryController controllerA = new InventoryController(managedService, new SkuAdmissionGate(), GATE_TIMEOUT_MILLIS);
        InventoryController controllerB = new InventoryController(managedService, new SkuAdmissionGate(), GATE_TIMEOUT_MILLIS);

        long successCount = fireConcurrentControllerDecrements(controllerA, controllerB);

        assertThat(successCount)
                .as("at most %d of %d concurrent requests should succeed for %d available units, across BOTH instances",
                        INITIAL_QUANTITY / QUANTITY_PER_REQUEST, CONCURRENT_REQUESTS, INITIAL_QUANTITY)
                .isLessThanOrEqualTo(INITIAL_QUANTITY / QUANTITY_PER_REQUEST);
        assertThat(repository.findBySku(sku).orElseThrow().getAvailableQuantity()).isZero();
    }

    /**
     * Calls the real {@link InventoryController#decrement} method — whatever it
     * internally wires to. If a future regression swaps its call from {@code
     * decrementPessimistic} back to {@code decrementNaive} (the exact bug this test
     * was written to catch), this test starts failing.
     */
    private long fireConcurrentControllerDecrements(InventoryController controllerA, InventoryController controllerB) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        DecrementRequest request = new DecrementRequest(QUANTITY_PER_REQUEST);

        for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
            InventoryController controller = (i % 2 == 0) ? controllerA : controllerB;
            futures.add(executor.submit(() -> {
                startLatch.await();
                try {
                    controller.decrement(sku, request);
                    return true;
                } catch (ResponseStatusException tooManyRequestsOrConflict) {
                    return false;
                }
            }));
        }
        startLatch.countDown();

        long successCount = 0;
        for (Future<Boolean> future : futures) {
            if (future.get()) {
                successCount++;
            }
        }
        executor.shutdown();
        return successCount;
    }
}
