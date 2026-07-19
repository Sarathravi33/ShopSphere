package com.shopsphere.inventoryservice.inventory;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit tests, no Spring context and no database — {@link SkuAdmissionGate} is
 * plain {@link java.util.concurrent.locks.ReentrantLock} usage, testable in isolation.
 */
class SkuAdmissionGateTest {

    @Test
    void secondCallerTimesOutWhileFirstStillHoldsTheGate() throws Exception {
        SkuAdmissionGate gate = new SkuAdmissionGate();
        CountDownLatch firstIsHoldingTheGate = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Future<Optional<String>> first = executor.submit(() -> gate.withGate("SKU-X", Duration.ofSeconds(5), () -> {
            firstIsHoldingTheGate.countDown();
            awaitQuietly(releaseFirst);
            return "first-done";
        }));

        firstIsHoldingTheGate.await(2, TimeUnit.SECONDS);

        Optional<String> secondResult = gate.withGate("SKU-X", Duration.ofMillis(100), () -> "second-done");
        assertThat(secondResult).isEmpty();

        releaseFirst.countDown();
        assertThat(first.get()).contains("first-done");
        executor.shutdown();
    }

    @Test
    void secondCallerSucceedsOnceFirstReleasesWithinTheTimeout() throws Exception {
        SkuAdmissionGate gate = new SkuAdmissionGate();
        CountDownLatch firstIsHoldingTheGate = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Future<Optional<String>> first = executor.submit(() -> gate.withGate("SKU-Y", Duration.ofSeconds(5), () -> {
            firstIsHoldingTheGate.countDown();
            sleepQuietly(50); // brief hold, well within the second caller's timeout below
            return "first-done";
        }));

        firstIsHoldingTheGate.await(2, TimeUnit.SECONDS);

        Optional<String> secondResult = gate.withGate("SKU-Y", Duration.ofSeconds(2), () -> "second-done");
        assertThat(secondResult).contains("second-done");
        assertThat(first.get()).contains("first-done");
        executor.shutdown();
    }

    @Test
    void differentSkusDoNotContendForTheSameGate() throws Exception {
        SkuAdmissionGate gate = new SkuAdmissionGate();
        CountDownLatch firstIsHoldingTheGate = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Future<Optional<String>> first = executor.submit(() -> gate.withGate("SKU-A", Duration.ofSeconds(5), () -> {
            firstIsHoldingTheGate.countDown();
            awaitQuietly(releaseFirst);
            return "first-done";
        }));

        firstIsHoldingTheGate.await(2, TimeUnit.SECONDS);

        // A different SKU's gate is independent — should succeed immediately even
        // though "SKU-A" is currently held.
        Optional<String> otherSkuResult = gate.withGate("SKU-B", Duration.ofMillis(100), () -> "other-sku-done");
        assertThat(otherSkuResult).contains("other-sku-done");

        releaseFirst.countDown();
        assertThat(first.get()).contains("first-done");
        executor.shutdown();
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
