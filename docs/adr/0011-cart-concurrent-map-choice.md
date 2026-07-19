# 0011. ConcurrentHashMap for the cart's write-through cache

## Context
`CartService` fronts Redis with a local, in-process cache so a cart already touched
recently doesn't round-trip to Redis on every read. That cache needs to be safe under
concurrent requests — including two requests hitting the *same* cart at once (a user
double-clicking "add to cart," or a retried request) and many requests hitting
*different* carts at once (completely normal traffic — every customer has their own
cart).

## Decision
`ConcurrentHashMap<String, Cart>`, mutated exclusively through
`compute`/`computeIfAbsent` (see `CartService`) — never an external
`synchronized` block, never `Collections.synchronizedMap`, never `Hashtable`.

## Why, at the depth concepts.md's "HashMap Internals" section goes into
`ConcurrentHashMap` shares `HashMap`'s bucket/chain/tree structure, but replaces "no
locking at all" with **per-bucket locking**: `compute`'s remapping function runs while
holding a lock scoped to the specific bin the key hashes into, not the whole table.
Two `compute` calls for the same `cartId` contend for that one bin's lock and are
correctly serialized (the second call sees the first's fully-applied update, not a
half-applied one). Two `compute` calls for *different* `cartId`s very likely hash into
different bins and proceed with **no contention at all** between them.

`Collections.synchronizedMap` (and, equivalently, a `synchronized` method wrapping a
plain `HashMap`) takes the opposite approach: one mutex for the entire map, acquired on
every single operation regardless of which key is involved. Two threads updating two
completely unrelated carts still queue up behind each other. `Hashtable` — the
pre-`ConcurrentHashMap` legacy option — has exactly this same single-lock-for-everything
design internally.

## The numbers, not just the claim
`ConcurrentHashMapVsSynchronizedThroughputTest` isolates just this variable — no Redis,
no network, a fixed 5ms artificial delay standing in for "the work done per update," 16
independent keys, 10 updates each (160 total operations):

- **`ConcurrentHashMap`: 72ms** — close to the theoretical best case (`10 ops x 5ms =
  50ms`; the different keys' updates run essentially in parallel).
- **Single lock (`Collections.synchronizedMap`-equivalent): 884ms** — close to the
  theoretical worst case (`160 ops x 5ms = 800ms`; every operation serialized
  regardless of key).
- **12.3x faster**, against a ~16x theoretical ceiling (the gap is thread-scheduling
  and JIT overhead, not a flaw in the reasoning).

`CartConcurrentAddTest` separately proves the *correctness* half against the real
Redis-backed `CartService`: 50 concurrent `+1` additions to the same cart/product
produce exactly 50, not fewer — `compute`'s per-bin locking loses no updates despite
the concurrency.

## Consequences
- Cart operations for different customers never contend with each other, regardless of
  request volume — this scales with traffic the way `Collections.synchronizedMap`
  fundamentally cannot.
- Correctness for the same cart under concurrent requests doesn't depend on the caller
  doing anything extra (no explicit locking, no optimistic-retry loop) — `compute`
  handles it.
- The trade-off: `ConcurrentHashMap` gives up strict global ordering guarantees across
  different keys (there's no single lock to serialize the whole map's view at a point
  in time) — irrelevant here, since nothing in this domain needs a consistent snapshot
  across multiple *different* customers' carts simultaneously.

## Alternatives rejected
- **`Collections.synchronizedMap`**: rejected — single lock for the whole map, proven
  ~12x slower under realistic concurrent load across independent carts, for a
  correctness guarantee (whole-map atomicity) nothing here needs.
- **`Hashtable`**: same single-lock design as `synchronized Map`, plus it predates the
  modern `java.util.concurrent` locking primitives entirely — no reason to reach for it
  over `ConcurrentHashMap` in code written today.
- **An external per-cart lock registry** (a `ConcurrentHashMap<String, ReentrantLock>`,
  the same pattern `SkuAdmissionGate` uses in inventory-service): would work, but is
  strictly more machinery than `ConcurrentHashMap.compute` already provides built-in —
  no reason to hand-roll per-key locking when the map itself already does it.
