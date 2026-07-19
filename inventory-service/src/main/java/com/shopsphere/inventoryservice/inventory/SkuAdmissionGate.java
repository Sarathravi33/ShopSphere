package com.shopsphere.inventoryservice.inventory;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * A fail-fast, per-SKU, in-process admission gate — <b>not</b> the correctness fix for
 * concurrent decrements (that's {@link InventoryService#decrementPessimistic}'s DB row
 * lock, which is correct on its own even without this class). This exists to protect a
 * single hot SKU from a thundering herd: under heavy concurrent load for one popular
 * item, every request would otherwise queue up waiting on the same Postgres row lock.
 * This gate lets all but one caller per SKU fail fast instead of piling up.
 *
 * <p><b>Why {@link ReentrantLock#tryLock(long, TimeUnit)} instead of
 * {@code synchronized}:</b> {@code synchronized} has no timeout — a blocked thread
 * waits indefinitely (or until the JVM's thread pool is exhausted). {@code tryLock}
 * with a bounded timeout lets a caller give up gracefully and return a "try again"
 * response instead.
 *
 * <p><b>Why this is safe despite {@link ReentrantLock} being thread-owned:</b> the
 * lock is acquired and released within the same method call, by the same thread, via
 * {@link #withGate} — never held open across separate requests/threads. A design that
 * acquired the lock on one HTTP request and released it on a later one would be a
 * misuse of {@code ReentrantLock} ({@link ReentrantLock#unlock()} throws
 * {@code IllegalMonitorStateException} if called by a different thread than the one
 * that locked it) — see docs/adr/0010-sku-admission-gate.md.
 */
@Component
public class SkuAdmissionGate {

    private final ConcurrentHashMap<String, ReentrantLock> gatesBySku = new ConcurrentHashMap<>();

    /**
     * Runs {@code criticalSection} while holding this SKU's gate, or returns
     * {@link Optional#empty()} if the gate isn't free within {@code timeout}.
     *
     * @param sku            the SKU whose gate to acquire
     * @param timeout        how long to wait for the gate before giving up
     * @param criticalSection the work to run once the gate is held
     * @return the critical section's result, or empty if the gate timed out
     * @throws InterruptedException if the current thread is interrupted while waiting
     */
    public <T> Optional<T> withGate(String sku, Duration timeout, Supplier<T> criticalSection) throws InterruptedException {
        ReentrantLock lock = gatesBySku.computeIfAbsent(sku, ignoredKey -> new ReentrantLock());

        if (!lock.tryLock(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            return Optional.empty();
        }
        try {
            return Optional.of(criticalSection.get());
        } finally {
            lock.unlock();
        }
    }
}
