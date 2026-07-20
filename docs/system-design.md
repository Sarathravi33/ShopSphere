# ShopSphere — System Design: Trade-off Analysis & Scalability Thinking

This document doesn't restate the ADRs — it explains the *shape* of the decisions
already made across Phases 0–10 and why that shape is coherent, not accidental. Every
claim below traces to a specific ADR, test, or a real number observed while building
this project; where a claim can't be traced that way, it isn't included.

---

## 1. Trade-off analysis

### 1.1 Orchestration vs choreography — both exist, deliberately, on opposite sides of one boundary

`OrderSagaOrchestrator` (docs/adr/0014) and `OrderEventNotificationListener`
(docs/adr/0023) are the two ends of the same spectrum, chosen for opposite reasons on
purpose:

- **Checkout is orchestrated** because its participant set is closed and known in
  advance (pricing, inventory, payment, shipment — never a fifth), the steps are
  strictly sequential (shipment cannot be requested before payment succeeds), and the
  caller needs a single synchronous answer about *this specific order's* state.
  `OrderStatus` (`PENDING` → `INVENTORY_RESERVED` → `PAYMENT_CHARGED` →
  `SHIPMENT_CREATED` → `COMPLETED`, or → `COMPENSATING` → `CANCELLED`) is a plain
  column on the `orders` row — the saga's current state is always a normal, queryable
  fact, not something reconstructable only by replaying events.
- **Notification is choreographed** because its participant set is open-ended by
  design (today it's one consumer of `order-events`; a loyalty-points service or a
  fraud-review trigger could subscribe tomorrow with zero change to order-service),
  and nothing about "send a confirmation email" needs to block or be blocked by
  anything else reacting to the same event.

The cost of orchestration (order-service must know about and directly call every
participant — adding a fifth saga step means editing `OrderSagaOrchestrator`) and the
cost of choreography (understanding "everything that happens when an order
completes" means checking every independent consumer of `order-events`, not one
class) are both real and both accepted, on the sides where they're cheapest to pay.

### 1.2 Sync vs async — the line is drawn at "does the caller need to know right now"

Three concrete decisions sit on this line, and none of them landed by default:

- **Checkout stays synchronous through payment, then goes async for shipment**
  (docs/adr/0019). A payment either succeeded or didn't, *right now* — that's a fact
  the caller needs before the HTTP response returns. A carrier booking's completion
  time is inherently unbounded and external; forcing it onto the request thread would
  mean either the response hangs on a third party's latency or a fake synchronous
  wrapper that lies about the real integration shape. `POST /api/orders/checkout`
  returning `PAYMENT_CHARGED`, not `COMPLETED`, is the visible consequence of this
  choice.
- **The checkout endpoint itself runs through a bounded `ThreadPoolExecutor`**
  (core=max=4, `ArrayBlockingQueue` capacity 8, `CallerRunsPolicy` — docs/adr/0016),
  not directly on the Tomcat request thread. A burst beyond pool+queue capacity
  doesn't fail fast or queue unboundedly — it runs synchronously on the calling
  thread instead, deliberately throttling load against pricing-service/
  inventory-service rather than either rejecting a checkout outright or letting the
  queue grow without limit.
- **Notification-service's customer email is synchronous (gates the Kafka ack);
  its ops-channel ping is `@Async` fire-and-forget** (docs/adr/0021). Same event,
  two different sync/async answers, because they have different consistency
  requirements — one must not be lost or duplicated, the other is best-effort by
  design.

### 1.3 Monolith-vs-microservice boundary for this domain

The service boundaries drawn in this project (catalog, inventory, cart, pricing,
order, payment, shipping, notification, bulk-import, batch) track *independent
failure and scaling domains*, not org-chart convenience — there's no team boundary
reason for any of them here. The clearest evidence this boundary is real rather than
cosmetic: payment-service's CircuitBreaker/Bulkhead tuning (docs/adr/0018) exists
specifically because a payment-gateway outage must not cascade into order-service
being unable to accept checkouts at all — that isolation only means something if
payment-service is a genuinely separate failure domain, not a package inside
order-service.

The one deliberate exception to strict service boundaries is batch-service's two
read-only cross-service datasources into `order_db` and `bulk_import_db`
(docs/adr/0026) — a reporting/batch job reading another service's data directly is
one of the few real-world cases where the "expose everything through an API" purity
would cost more (network + serialization overhead over potentially millions of rows,
plus a bulk-export API shape order-service would only ever need for this one caller)
than it buys. The boundary that was *not* crossed is the mirror case: batch-service
never writes into another service's database — the bulk price-update job's output
stays in batch-service's own `product_price_snapshot` table, explicitly not
catalog-service's real `products` table.

### 1.4 Consistency vs availability — different answers per service, on purpose

- **Inventory chooses consistency over throughput, explicitly.** `SkuAdmissionGate`
  (a `ConcurrentHashMap<String, ReentrantLock>`, one lock per SKU, docs/adr/0010)
  serializes every decrement attempt against the *same* SKU behind a single lock,
  returning `429` rather than accepting a request it can't yet safely process.
  Pessimistic row locking (`SELECT ... FOR UPDATE`) was proven, not assumed, to
  prevent overselling: 10 concurrent requests for 2 units each against a SKU with 10
  available correctly leave the row at exactly 0, where the naive version let all 10
  succeed (docs/adr/0009) — the exact overselling this design exists to prevent.
- **Cart chooses availability and throughput over strict serialization.**
  `ConcurrentHashMap.compute` (no explicit lock) measured 12.3x faster than a
  single-lock equivalent under concurrent, independent-key load (72ms vs 884ms for
  160 operations — docs/adr/0011) — safe specifically because different carts don't
  contend with each other, unlike inventory's SKU rows which genuinely do.
- **Kafka's durability settings are consistency-over-throughput for the event log
  itself.** `order-events`: replication factor 3, `min.insync.replicas=2`,
  idempotent producer with `acks=all`. Proven live, not configured and hoped: 60
  messages produced while a broker was killed mid-stream, zero producer errors, and
  all 60 present on full replay after leader failover (docs/adr/0013).
- **Notification-service is eventually consistent by design, with an explicit
  idempotency backstop.** A redelivered message after a crash-before-ack must not
  double-send — proven via a real Redis `SETNX`-style claim, not assumed
  (docs/adr/0021). The choice to accept "at least once, deduplicated" rather than
  "exactly once" here is deliberate: exactly-once delivery semantics wouldn't help
  anyway, since the actual side effect (an email) happens outside Kafka's transaction
  boundary entirely.

---

## 2. Scalability thinking

### 2.1 Scales horizontally with zero coordination

- **catalog-service** — every request is a stateless read against its own database;
  running N instances behind the gateway requires no shared state and no
  coordination between instances at all.
- **notification-service** — an independent consumer group scales by adding
  instances (bounded by `order-events`' partition count) and needs zero
  coordination with order-service to do it; proven live by running 3 instances and
  killing one, with `CooperativeStickyAssignor` redistributing the dead instance's
  partitions to survivors from their last committed offset (docs/adr/0020) with no
  stop-the-world pause. The one real limit found here: per-instance `concurrency`
  must be sized to `partitions ÷ instance count`, not left at the single-instance
  default — running 3 instances all at `concurrency=6` genuinely starved 2 of 3
  instances of any partition (18 consumers competing for 6 partitions), caught live,
  not theoretical.
- **pricing-service** — pure computation given the request's inputs, no database, no
  Redis; horizontally scaling it is exactly as simple as it sounds.
- **batch-service's partitioned settlement step** scales *within* one Job run by
  adding worker threads (`TaskExecutorPartitionHandler`, docs/adr/0027) — measured
  2062ms single-threaded vs 594ms with 4-way partitioning on 300 orders, a real
  ~3.5x improvement, not a theoretical one.

### 2.2 Needs partition-key discipline

- **order-service** — `order-events` is partitioned by `customerId` specifically so
  per-customer event ordering is preserved across partitions; scaling consumer
  parallelism means scaling partition count, and the partition key choice is what
  makes that safe rather than silently reordering one customer's events relative to
  each other.
- **inventory-service** — the natural partition key is the SKU itself: contention
  only exists *within* a SKU (docs/adr/0009's pessimistic-lock proof), never across
  different SKUs, which is exactly why `SkuAdmissionGate`'s per-SKU lock map
  (docs/adr/0010) scales by SKU cardinality rather than degrading as the catalog
  grows.
- **batch-service's settlement partitioner** uses order-id ranges as its partition
  key (docs/adr/0026/0027) specifically because `orders` has no region column and
  order IDs are a real, monotonic, evenly-splittable key already available — the
  concept (a partitioned step, genuinely parallel workers) doesn't require inventing
  a business dimension order-service's schema doesn't have.

### 2.3 A deliberate single logical bottleneck

**Inventory's authoritative stock count is a bottleneck by design, not a missed
optimization.** Every other scaling decision in this project optimizes for
throughput; this one deliberately doesn't, because the business invariant it
protects (never sell more than physically exists) is worth more than the throughput
it costs. The evidence this is a considered trade, not an oversight: docs/adr/0009
documents and measures three *rejected* alternatives (naive/no locking — provably
oversells; `synchronized` on a single instance — provably fails the moment a second
instance exists) before landing on pessimistic row locking specifically because it's
the only one that stays correct under both concurrent requests *and* multiple
service instances. A single logical bottleneck that's actually correct beats a
horizontally-scalable one that quietly oversells.

### 2.4 Real numbers as the scalability evidence, not descriptions of scalability

Every scaling/concurrency claim in this project is backed by a number obtained by
actually running the thing, not a description of expected behavior:

| Claim | Real measured evidence |
|---|---|
| Virtual threads beat a bounded platform pool for I/O-bound fan-out | 5000 subscribers, 3 runs: ~2.7-3.1x speedup (docs/adr/0022) |
| Memory-mapping wins far more for random access than sequential | ~230-250x (random) vs ~2.5-2.8x (sequential), 3 runs (docs/adr/0025) |
| ConcurrentHashMap beats single-lock structures under independent-key load | 12.3x (72ms vs 884ms), docs/adr/0011 |
| Partitioning a batch step genuinely parallelizes it | 2062ms → 594ms (~3.5x), docs/adr/0027 |
| Chunked batch writes handle real "large volume" scale | 500,000 rows in ~34s (~14,500 rows/sec), `PriceUpdateJobThroughputTest` |
| Kafka survives a broker failure with the configured durability settings | 60/60 messages recovered after a mid-stream broker kill, docs/adr/0013 |

The pattern across all of them: run it three times if the result could plausibly be
noise (docs/adr/0022, 0025), and let the real number revise the hypothesis rather
than confirm it — docs/adr/0025's sequential-mmap result was *faster* than plain
buffered writes, contradicting the initial "mmap shouldn't help sequential writes"
assumption, and the ADR reports that contradiction rather than smoothing it over.
