# 0010. ReentrantLock-based per-SKU admission gate in front of the DB lock

## Context
`InventoryService.decrementPessimistic` (docs/adr/0009) is correct, but under heavy
concurrent load against one popular SKU, every request would still queue up waiting on
the same Postgres row lock — each one holding a pooled DB connection while it waits.
Enough concurrent requests for one hot SKU could exhaust the connection pool, degrading
*every other SKU's* requests too, not just the hot one's.

## Decision
`SkuAdmissionGate` — a `ConcurrentHashMap<String, ReentrantLock>`, one lock per SKU,
created on demand via `computeIfAbsent`. `InventoryController.decrement` calls
`skuAdmissionGate.withGate(sku, timeout, () -> inventoryService.decrementPessimistic(...))`:
if the gate isn't free within the configured timeout (`inventory.admission-gate.timeout-millis`,
default 200ms), the request fails fast with `429 Too Many Requests` instead of
occupying a DB connection while it waits.

## Why `ReentrantLock.tryLock(timeout)`, not `synchronized`
`synchronized` has no timeout — a blocked thread waits indefinitely (or until the
surrounding request framework's own timeout fires, which is a much blunter and later
signal). `tryLock(long, TimeUnit)` lets the gate give up on its own terms and return a
clear, fast "try again" response.

## Why this doesn't hit the ReentrantLock thread-ownership trap
`ReentrantLock.unlock()` must be called by the same thread that called `lock()`/
`tryLock()` — it throws `IllegalMonitorStateException` otherwise. A design that
acquired the lock on one HTTP request and released it on a *later, separate* request
would violate this the moment a different thread (as HTTP requests normally are)
handled the release. `SkuAdmissionGate.withGate` avoids this entirely: the lock is
acquired and released within one method call, on one thread, inside a `try/finally` —
never held open across requests. `SkuAdmissionGateTest` proves the timeout/success
behavior and that different SKUs don't contend with each other, all without a Spring
context or database.

## Consequences
- A popular SKU under heavy load sheds excess requests immediately (429) instead of
  piling up DB connections — protects the connection pool, and therefore every other
  SKU's requests, from one hot key's contention.
- This is **not** the correctness mechanism — `decrementPessimistic` is correct on its
  own, with or without this gate in front of it (see docs/adr/0009). The gate is purely
  about failing fast under load, layered on top of a fix that doesn't need it to be
  correct.
- A client that receives 429 must retry — this pushes a small amount of complexity to
  callers, but only under genuine contention, not on every call (unlike the optimistic
  locking path in docs/adr/0009, which pushes retry complexity onto *every* concurrent
  caller regardless of load).

## Alternatives rejected
- **A cross-request "hold" using `ReentrantLock`** (acquire on one call, release on a
  later one, e.g. spanning a whole checkout flow): rejected outright — this is exactly
  the thread-ownership misuse described above. A real cross-request reservation would
  need a different mechanism (a persisted hold row with a TTL, or a distributed lock
  with a lease), not a JVM-local `ReentrantLock`.
- **No admission control at all, rely solely on the DB row lock**: correct but leaves
  the connection-pool-exhaustion risk on the table for a hot SKU under real load — the
  whole reason this class exists.
