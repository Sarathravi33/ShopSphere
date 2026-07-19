package com.shopsphere.cartservice.cart;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Backs the throughput half of docs/adr/0011-cart-concurrent-map-choice.md: for
 * updates spread across many independent keys, {@code ConcurrentHashMap.compute}
 * parallelizes across keys while a single-lock structure (a {@code synchronized}
 * block, or equivalently {@link Collections#synchronizedMap}) serializes
 * <em>every</em> key through one mutex, regardless of which key is touched.
 *
 * <p>Deliberately isolated from {@link CartService}/Redis — real network I/O would
 * dwarf and mask the lock-contention difference this test exists to demonstrate. A
 * fixed artificial delay stands in for "the work done per cart update" in both
 * versions, so the only variable is lock granularity.
 *
 * <p>Not a JMH-grade benchmark (JIT warmup, GC pauses, and OS scheduling all add
 * noise) — the assertion threshold is deliberately loose (expects at least a 3x
 * difference when the theoretical difference is ~{@code NUM_KEYS}x) specifically so
 * this stays reliable in CI/on a loaded machine while still proving the effect is
 * real, not noise.
 */
class ConcurrentHashMapVsSynchronizedThroughputTest {

    private static final int NUM_KEYS = 16;
    private static final int OPS_PER_KEY = 10;
    private static final int TOTAL_OPS = NUM_KEYS * OPS_PER_KEY;
    private static final long SIMULATED_WORK_MILLIS = 5;

    @Test
    void concurrentHashMapIsMeaningfullyFasterThanASingleLockAcrossManyKeys() throws Exception {
        long concurrentHashMapDuration = timeConcurrentUpdates(this::updateViaConcurrentHashMap);
        long singleLockDuration = timeConcurrentUpdates(this::updateViaSingleLock);

        System.out.printf(
                "ConcurrentHashMap: %dms, single-lock: %dms, ratio: %.1fx (%d keys x %d ops, %dms simulated work each)%n",
                concurrentHashMapDuration, singleLockDuration,
                singleLockDuration / (double) Math.max(concurrentHashMapDuration, 1),
                NUM_KEYS, OPS_PER_KEY, SIMULATED_WORK_MILLIS);

        // Theoretical best case: ConcurrentHashMap ~= OPS_PER_KEY x delay (all NUM_KEYS
        // keys' updates run in parallel); single-lock ~= TOTAL_OPS x delay (everything
        // serialized). That's roughly a NUM_KEYS-fold difference; asserting a much
        // smaller 3x margin keeps this robust to scheduling noise while still failing
        // if the two approaches were ever accidentally equivalent.
        assertThat(concurrentHashMapDuration)
                .as("ConcurrentHashMap (per-key locking) should be well under a third of the single-lock duration")
                .isLessThan(singleLockDuration / 3);
    }

    private long timeConcurrentUpdates(java.util.function.BiConsumer<Integer, Integer> updateFn) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(TOTAL_OPS);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(TOTAL_OPS);

        for (int key = 0; key < NUM_KEYS; key++) {
            for (int op = 0; op < OPS_PER_KEY; op++) {
                int keyIndex = key;
                executor.submit(() -> {
                    awaitQuietly(startLatch);
                    updateFn.accept(keyIndex, 1);
                    doneLatch.countDown();
                });
            }
        }

        long start = System.nanoTime();
        startLatch.countDown();
        doneLatch.await(30, TimeUnit.SECONDS);
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        executor.shutdown();
        return elapsedMillis;
    }

    private final ConcurrentHashMap<Integer, Integer> concurrentHashMap = new ConcurrentHashMap<>();

    private void updateViaConcurrentHashMap(int key, int delta) {
        concurrentHashMap.compute(key, (k, current) -> {
            sleepQuietly(SIMULATED_WORK_MILLIS);
            return (current == null ? 0 : current) + delta;
        });
    }

    private final Map<Integer, Integer> singleLockMap = Collections.synchronizedMap(new HashMap<>());
    private final Object globalLock = new Object();

    private void updateViaSingleLock(int key, int delta) {
        // One lock for the whole map, exactly like Collections.synchronizedMap's
        // internal mutex or a `synchronized` method would be — every key's update
        // contends with every other key's update, not just updates to the same key.
        synchronized (globalLock) {
            sleepQuietly(SIMULATED_WORK_MILLIS);
            singleLockMap.merge(key, delta, Integer::sum);
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
