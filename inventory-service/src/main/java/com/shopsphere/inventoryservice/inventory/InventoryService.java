package com.shopsphere.inventoryservice.inventory;

import jakarta.persistence.OptimisticLockException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Four decrement strategies for the same problem, kept side by side on purpose — this
 * class *is* the Phase 3 concurrency exercise, not just its shipped result. Only
 * {@link #decrementPessimistic} is ever called from {@link InventoryController}; the
 * other three exist for their respective tests to prove (or disprove) correctness
 * under concurrent access. See docs/adr/0009-inventory-concurrency-control.md for the
 * full reasoning and docs/adr/0010-sku-admission-gate.md for the gate wrapping the
 * shipped path.
 */
@Service
public class InventoryService {

    /**
     * Artificial delay between the read and the write in {@link #applyDecrement} —
     * exists purely to widen the race window so the naive/synchronized tests fail
     * deterministically instead of depending on OS thread-scheduling luck. A real
     * production race doesn't need this; a reliable automated test proving one exists
     * does.
     */
    private static final long RACE_WINDOW_MILLIS = 30;

    /** One JVM-local monitor per {@code InventoryService} instance — see {@link #decrementSynchronizedInProcess}. */
    private final Object instanceLock = new Object();

    private final InventoryItemRepository repository;

    public InventoryService(InventoryItemRepository repository) {
        this.repository = repository;
    }

    public InventoryItem create(String sku, int initialQuantity) {
        return repository.save(new InventoryItem(sku, initialQuantity));
    }

    public InventoryItem getBySku(String sku) {
        return repository.findBySku(sku)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No inventory item for sku " + sku));
    }

    /**
     * Step 1 of the exercise: no protection whatsoever. Read the row, check quantity,
     * sleep (see {@link #RACE_WINDOW_MILLIS}), write. Two threads can both pass the
     * check before either writes — a classic lost-update race. Never called from the
     * controller; exists only for {@code InventoryNaiveConcurrencyTest} to reproduce
     * overselling.
     */
    public DecrementResult decrementNaive(String sku, int quantity) {
        return applyDecrement(sku, quantity);
    }

    /**
     * Step 2: wraps the exact same logic in a {@code synchronized} block scoped to
     * {@link #instanceLock} — <b>this object's own monitor</b>. Correctly serializes
     * concurrent calls made through <em>this one {@code InventoryService} instance</em>
     * (proven by {@code InventorySynchronizedSingleInstanceTest}), but a second,
     * independently-constructed {@code InventoryService} instance (standing in for a
     * second deployed copy of this service in a real multi-instance deployment) has
     * its own, different {@code instanceLock} object — so two instances still race
     * against each other on the same database row (proven by
     * {@code InventorySynchronizedCrossInstanceTest}). This is the "red herring" the
     * plan's senior-assessment bar asks about.
     */
    public DecrementResult decrementSynchronizedInProcess(String sku, int quantity) {
        synchronized (instanceLock) {
            return applyDecrement(sku, quantity);
        }
    }

    /**
     * Step 3 (the real fix, and the only one {@link InventoryController} calls): locks
     * the row in Postgres itself via {@code SELECT ... FOR UPDATE}
     * ({@link InventoryItemRepository#findBySkuForUpdate}), so the lock is enforced by
     * the database, not the JVM — correct regardless of how many instances of this
     * service are running, because there's exactly one row and exactly one lock on it.
     * Postgres's default {@code READ_COMMITTED} isolation is sufficient here; the row
     * lock itself is what prevents the race, not a stronger isolation level — see
     * docs/adr/0009 for why {@code SERIALIZABLE} would be unnecessary overhead.
     */
    @Transactional
    public DecrementResult decrementPessimistic(String sku, int quantity) {
        InventoryItem item = repository.findBySkuForUpdate(sku)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No inventory item for sku " + sku));

        if (item.getAvailableQuantity() < quantity) {
            return new DecrementResult.InsufficientStock(item.getAvailableQuantity(), quantity);
        }
        item.setAvailableQuantity(item.getAvailableQuantity() - quantity);
        return new DecrementResult.Success(item.getAvailableQuantity());
    }

    /**
     * Releases previously-reserved stock back — the compensating action for a Saga
     * that reserved stock via {@link #decrementPessimistic} and then failed at a later
     * step (order-service, Phase 5). Same row lock as the decrement path, for the same
     * reason: correct regardless of instance count, no JVM-local state involved.
     *
     * @return the new available quantity after the release
     */
    @Transactional
    public int increment(String sku, int quantity) {
        InventoryItem item = repository.findBySkuForUpdate(sku)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No inventory item for sku " + sku));
        item.setAvailableQuantity(item.getAvailableQuantity() + quantity);
        return item.getAvailableQuantity();
    }

    /**
     * Step 3's alternative: no row lock at all — relies entirely on the {@code
     * @Version} column. Two concurrent transactions can both read the same version,
     * but only the first to commit succeeds; the second's {@code UPDATE ... WHERE
     * version = ?} matches zero rows, and Hibernate raises {@link OptimisticLockException}
     * at commit. Correct (never oversells — proven by {@code InventoryOptimisticLockingTest}),
     * but requires the caller to retry on conflict, unlike the pessimistic path where
     * the second transaction simply waits for the lock instead of failing. Not used by
     * the controller; kept as the documented alternative in docs/adr/0009.
     *
     * @throws OptimisticLockException if another transaction committed a change to
     *                                  this row first — callers needing correctness
     *                                  under contention must catch this and retry
     */
    @Transactional
    public DecrementResult decrementOptimistic(String sku, int quantity) {
        InventoryItem item = repository.findBySku(sku)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No inventory item for sku " + sku));

        if (item.getAvailableQuantity() < quantity) {
            return new DecrementResult.InsufficientStock(item.getAvailableQuantity(), quantity);
        }
        // Same reasoning as applyDecrement's sleep: widens the window so concurrent
        // test transactions reliably read the same version before either commits,
        // instead of the conflict being timing-luck-dependent.
        sleepQuietly(RACE_WINDOW_MILLIS);
        item.setAvailableQuantity(item.getAvailableQuantity() - quantity);
        return new DecrementResult.Success(item.getAvailableQuantity());
    }

    /**
     * The naive read-check-sleep-write sequence shared by {@link #decrementNaive} and
     * {@link #decrementSynchronizedInProcess}. Deliberately <em>not</em>
     * {@code @Transactional} — each repository call below auto-commits independently,
     * so there is no atomicity spanning the read and the write at all, which is
     * exactly the bug being demonstrated. (Contrast with {@link #decrementPessimistic}
     * and {@link #decrementOptimistic}, which are {@code @Transactional} so their read
     * and write happen in one transaction.)
     *
     * <p>Writes via {@link InventoryItemRepository#bulkUpdateAvailableQuantity}, not
     * {@code repository.save(item)} — {@code save()} on a managed entity would go
     * through Hibernate's {@code @Version} check regardless of intent, which would
     * accidentally make this "naive" path conflict-safe. See that method's Javadoc.
     */
    private DecrementResult applyDecrement(String sku, int quantity) {
        InventoryItem item = repository.findBySku(sku)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No inventory item for sku " + sku));

        if (item.getAvailableQuantity() < quantity) {
            return new DecrementResult.InsufficientStock(item.getAvailableQuantity(), quantity);
        }

        sleepQuietly(RACE_WINDOW_MILLIS);

        int newQuantity = item.getAvailableQuantity() - quantity;
        repository.bulkUpdateAvailableQuantity(sku, newQuantity);
        return new DecrementResult.Success(newQuantity);
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
