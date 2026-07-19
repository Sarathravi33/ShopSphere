# 0009. Inventory concurrency control: naive → synchronized → pessimistic DB lock

## Context
Concurrent decrements against the same SKU's stock count can oversell if not
protected. Four implementations were built side by side in `InventoryService`
specifically to falsify the tempting-but-wrong fixes before landing on the real one —
see `InventoryNaiveConcurrencyTest`, `InventorySynchronizedConcurrencyTest`,
`InventoryPessimisticConcurrencyTest`, `InventoryOptimisticLockingTest`, and
`InventoryIsolationLevelTest` for the concrete, numeric proof behind every claim below.

## Decision
Ship `InventoryService.decrementPessimistic` — `SELECT ... FOR UPDATE`
(`InventoryItemRepository.findBySkuForUpdate`, via `@Lock(PESSIMISTIC_WRITE)`) inside
an `@Transactional` method, running under Postgres's default `READ_COMMITTED`
isolation. `InventoryController` never calls anything else.

## What was tried first, and why each one failed or fell short

1. **Naive (read, check, write — no protection):** `InventoryNaiveConcurrencyTest`
   fires 10 concurrent requests for 2 units each against a SKU with 10 available (at
   most 5 should succeed). All 10 succeed — every thread reads "10 available" before
   any of them commits their decrement. Classic lost-update race.

2. **`synchronized` on the service instance:** `InventorySynchronizedConcurrencyTest`
   shows this genuinely fixes the race **when every request goes through the same
   `InventoryService` object** (exactly 5 of 10 succeed, as expected) — and then shows
   the exact same code failing the moment a second, independently-constructed
   `InventoryService` instance is introduced (more than 5 succeed again). The lock is a
   JVM object monitor; a second instance (standing in for a second deployed copy of
   this service, the normal case for any horizontally-scaled deployment) has its own,
   different monitor and never contends with the first. **This is the red herring**:
   it looks fixed in a single-instance local test and quietly stops working the moment
   this service runs more than one replica.

3. **The real fix — pessimistic row lock:** holds no JVM-local state at all, so there
   is no "second instance" variant to test — the lock lives in Postgres, on the row,
   not in any JVM's memory. `InventoryPessimisticConcurrencyTest` proves exactly 5 of
   10 succeed and the final quantity is exactly 0 (no lost updates), regardless of how
   many threads or conceptual "instances" are involved, because none of that is
   visible to Postgres — it only sees N transactions trying to lock the same row, and
   serializes them.

4. **Optimistic locking (`@Version`), documented alternative:**
   `InventoryOptimisticLockingTest` proves it never oversells either — but without a
   retry loop, true simultaneous contention (all 10 threads reading the same version
   before any commits) lets only the *first committer* through; the other 9 all
   conflict at commit time (`ObjectOptimisticLockingFailureException`) and are simply
   lost unless the caller retries. A second test proves that adding a bounded retry
   loop around it converges to the same correct outcome as the pessimistic path — at
   the cost of every caller needing that retry logic, versus zero extra logic for the
   pessimistic path (which just blocks and proceeds).

## Isolation level: `READ_COMMITTED` is sufficient, not `SERIALIZABLE`
The row lock from `SELECT ... FOR UPDATE` is what prevents the race — not a stronger
isolation level. `READ_COMMITTED` (Postgres's default, and what this method runs
under) is sufficient once the specific row in contention is locked; bumping to
`SERIALIZABLE` would add predicate-locking overhead and serialization-failure retries
for no additional correctness benefit on this specific access pattern.

`InventoryIsolationLevelTest` backs this with raw JDBC, bypassing JPA entirely, and
proves precisely two things instead of assuming a textbook anomaly table applies
unchanged:
- **No true dirty read is possible on Postgres at all** — requesting
  `TRANSACTION_READ_UNCOMMITTED` is silently treated as `READ_COMMITTED` by Postgres
  itself (documented behavior); an uncommitted write is never visible to another
  transaction regardless of the isolation level requested.
- **The anomaly `READ_COMMITTED` does allow is a non-repeatable read**: two reads in
  the same transaction can return two different committed values if another
  transaction commits in between. A third test shows `REPEATABLE_READ` preventing that
  exact same anomaly, for contrast.

## A real bug this exercise caught: `@Version` is entity-wide, not per-method
The first pass at this had `InventoryItem` annotated `@Version` and every write path
(including the naive one) calling `repository.save(item)`. That made the "naive" and
"synchronized" paths accidentally conflict-safe — Hibernate's automatic version check
applies to every `save()` on that entity regardless of which code path calls it, so
`InventoryNaiveConcurrencyTest` failed with `ObjectOptimisticLockingFailureException`
instead of demonstrating overselling. There is no way to make `@Version` apply to only
some call sites for one entity. Fixed by having the naive/synchronized paths write
through `InventoryItemRepository.bulkUpdateAvailableQuantity` — a bulk JPQL `UPDATE`
that bypasses the persistence context (and its version check) entirely, which is
itself a realistic stand-in for the kind of raw update naive code (or an
out-of-band SQL script) could issue without ever knowing the version column existed.

## Consequences
- The shipped decrement path is correct under real concurrent load, across however
  many instances of this service run, without requiring callers to implement retry
  logic.
- Concurrent requests for a hot SKU will queue behind the row lock rather than being
  rejected outright — acceptable for correctness, but see
  docs/adr/0010-sku-admission-gate.md for why an admission-control layer sits in front
  of it anyway.
- Every claim above is backed by a test that asserts an exact number (5, not "fewer";
  1, not "some"), not a qualitative "seems to work."

## Alternatives rejected
- **Optimistic locking as the shipped default**: rejected — correct, but pushes retry
  complexity onto every caller, and degrades badly (effectively one winner) under true
  simultaneous contention on a single hot row, which is exactly the access pattern a
  popular SKU produces.
- **`SERIALIZABLE` isolation**: rejected as unnecessary overhead once the row is
  explicitly locked — see above.
