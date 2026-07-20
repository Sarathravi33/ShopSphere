# Debugging Playbook

A fixed sequence for investigating a real defect, in order, without skipping steps
because the fix "seems obvious." Skipping steps is exactly how a fix that addresses
a symptom instead of a cause ships. The worked example below (§2) is a real
investigation carried out against this repository specifically to exercise the
playbook, not a hypothetical — every command, number, and test result in it actually
ran.

## 1. The six steps

1. **Reproduce.** Get a reliable, minimal, automated reproduction before touching any
   fix. "I saw it happen once" is not a reproduction; a test that fails on demand is.
   If the first reproduction attempt doesn't fail, that's real information too — it
   usually means the mental model of the bug is wrong, not that the bug isn't real.
2. **Isolate.** Narrow the failure to the smallest responsible scope — which layer,
   which class, which method — by checking whether adjacent, related tests still
   pass. Passing adjacent tests aren't noise; they're evidence about where the
   problem *isn't*, which is often more useful than a first guess about where it is.
3. **Hypothesize.** State a specific, falsifiable theory of the root cause — not "the
   concurrency handling is broken," but "the controller is calling method X instead
   of method Y." A hypothesis that can't be wrong isn't one.
4. **Instrument.** Test the hypothesis directly — a log line, a debugger breakpoint,
   or (often fastest, and always available in a version-controlled repo) `git diff`
   against the last known-good state. Don't add a fifth hypothesis before checking
   whether the first one is simply confirmable by looking.
5. **Fix.** Apply the minimal change that addresses the confirmed root cause. A fix
   that also refactors unrelated code makes the change harder to review and the
   causal story harder to trust.
6. **Regression test.** Add (or confirm) an automated test that fails on the old code
   and passes on the fix — proof the bug can't silently reappear, not just a note
   that it won't.

---

## 2. Worked example: a real regression, reintroduced and investigated on purpose

To exercise this playbook for real rather than just writing it, a genuine regression
was reintroduced into `inventory-service` on a throwaway branch
(`debugging-playbook-demo`), investigated by actually following the six steps above,
fixed, and given a regression test — all real commands, real test runs, real numbers.
The regression: `InventoryController.decrement` (line 112) was changed from calling
`InventoryService.decrementPessimistic` to `InventoryService.decrementNaive` — the
exact "wrong method wired" class of bug a bad merge resolution or an
over-confident refactor could introduce, since `InventoryService` deliberately keeps
four decrement strategies side by side (docs/adr/0009) and only one of them is
supposed to be reachable from the controller.

### Step 1 — Reproduce (and a real dead end worth keeping)

The first reproduction attempt was a single-instance concurrency test: fire 10
concurrent HTTP-equivalent decrement calls (2 units each) at a SKU seeded with 10
available units, through the real `SkuAdmissionGate` + `InventoryController` path.

**It passed — with the bug still in place.** This was the actual, literal first
result, not a hypothetical false start: `SkuAdmissionGate` (docs/adr/0010) serializes
*every* call for a given SKU behind a per-SKU `ReentrantLock`, regardless of which
inner `InventoryService` method is called. Within one JVM instance, that lock alone
prevents any two decrement calls for the same SKU from running concurrently at all —
`decrementNaive`'s missing database-level lock never gets exercised, because nothing
ever calls it while another call for the same SKU is in flight.

This dead end was itself useful information: it means the gate is *masking* the
regression, not fixing it, and the actual reproduction has to defeat the gate's
protection the same way a real deployment would — by involving a second instance.
The gate is a `ConcurrentHashMap<String, ReentrantLock>` field on one
`SkuAdmissionGate` object; two separate instances of the gate (standing in for two
deployed copies of inventory-service) have two separate, uncoordinated lock maps.
Rewriting the test to alternate calls between two independently-gated
`InventoryController` instances (mirroring the cross-instance pattern
`InventorySynchronizedConcurrencyTest` already established for exactly this class of
JVM-local-lock limitation) reproduced the bug immediately and reliably:

```
Expecting actual: 10L to be less than or equal to: 5L
```

10 of 10 concurrent requests succeeded against a SKU seeded with only 10 available
units (5 x 2 = 10 is the correct maximum) — a genuine, real oversell, not a
theoretical one.

### Step 2 — Isolate

Two existing test classes were run against the still-broken code to narrow the
blast radius:

- **`InventoryPessimisticConcurrencyTest`** (calls `decrementPessimistic` directly,
  bypassing the controller) — **passed.** This rules out the underlying locking
  method itself; whatever's broken is specifically in what the controller calls, not
  in `decrementPessimistic`'s own correctness.
- **`InventoryControllerTest.releasingRestoresPreviouslyDecrementedStock`** — **failed**,
  with a genuinely different symptom than the oversell: `expected 10 but was 14`.
  This is a single-threaded, single-transaction test (decrement 4, then release 4,
  expect back to 10) — no concurrency involved at all. The real cause: `decrementNaive`
  writes via a raw JPQL bulk `UPDATE`
  (`InventoryItemRepository.bulkUpdateAvailableQuantity`), which bypasses Hibernate's
  first-level cache entirely. The entity loaded earlier in the same transaction
  stayed stale at quantity 10 in the persistence context; the subsequent `release`
  call's read-modify-write computed `10 + 4 = 14` instead of `6 + 4 = 10`. This was a
  genuine second symptom the original hypothesis (concurrency bug) didn't predict —
  isolating against the *existing* test suite surfaced it for free, before any new
  code was written.

Together these two results pinpoint the regression precisely: the bug is neither in
`decrementPessimistic` nor in `decrementNaive` individually — both behave exactly as
documented — it's in *which one the controller calls*.

### Step 3 — Hypothesize

`InventoryController.decrement` is calling `inventoryService.decrementNaive` where it
should call `inventoryService.decrementPessimistic`.

### Step 4 — Instrument (a `git diff` settled it)

```
git diff inventory-service/.../InventoryController.java
```
```diff
-                    .withGate(sku, gateTimeout, () -> inventoryService.decrementPessimistic(sku, request.quantity()))
+                    .withGate(sku, gateTimeout, () -> inventoryService.decrementNaive(sku, request.quantity()))
```

No logging or debugger needed — the hypothesis from Step 3 was directly confirmable
against the last known-good state, since this was a version-controlled regression.
(A regression introduced by, say, an untracked config change or an external
dependency update would need actual runtime instrumentation instead — `git diff` is
the fastest tool available, not the only one.)

### Step 5 — Fix

Reverted the one line: `decrementNaive` → `decrementPessimistic`. Nothing else
changed.

### Step 6 — Regression test

`InventoryControllerConcurrencyTest` (new) proves the cross-instance invariant
through the real `InventoryController.decrement` method — not a hardcoded "correct"
method call in the test, so it actually breaks again if the controller's wiring
regresses. Writing it surfaced one more real, non-obvious detail: `decrementPessimistic`
is `@Transactional`, and that annotation only takes effect through Spring's proxy
around the *managed* bean — a bare `new InventoryService(repository)` (the pattern
`InventorySynchronizedConcurrencyTest` uses for its non-transactional method) has no
transactional proxy at all, and immediately throws `InvalidDataAccessApiUsageException:
Query requires transaction be in progress`. The working version uses the same
Spring-managed `InventoryService` bean for both "instances," varying only the
`SkuAdmissionGate` — which is the actually-correct test of the real invariant
(docs/adr/0010): safety must come from the database row lock, not the gate, so two
independent gates around the *same* real transactional service must still not be
able to oversell.

Final verification — the fixed code, the whole module:

```
mvn -pl inventory-service test
Tests run: 21, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

`InventoryControllerConcurrencyTest` (new), `InventoryControllerTest` (the
pre-existing stale-read symptom, now passing), and `InventoryPessimisticConcurrencyTest`
(never broken) all pass together.

### What this exercise actually demonstrated

- A concurrency bug's *first* reproduction attempt can pass even with the bug
  present — because of a second, unrelated protection layer (the admission gate)
  masking it within the scope tested. The fix wasn't "try harder with more threads,"
  it was recognizing the reproduction needed a different shape (cross-instance)
  entirely.
- Running the *existing* test suite against broken code, not just writing new tests,
  surfaced a second, genuinely different symptom (the stale-entity release bug) that
  the original hypothesis never predicted.
- The regression test itself needed its own mid-flight fix (the `@Transactional`
  proxy issue) — writing a good regression test is not always mechanical once you
  have a hypothesis; it can surface its own real gotchas.
