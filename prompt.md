# ShopSphere — Build Prompts

One ready-to-paste prompt per phase of [implementation_plan.md](implementation_plan.md). Use them one at a time, in order — paste a phase's prompt into a fresh (or continuing) Claude Code session once the prior phase is merged. Each prompt is self-contained: it re-states the goal, the concepts it must land, and the acceptance bar, so it works even in a session that hasn't seen the planning conversation.

Every prompt ends the same way on purpose: **no work is done until an ADR exists for the design call, and no phase is done until the seeded failure mode has actually been reproduced**, not just described. Don't let an implementation skip that.

**Standing rule from Phase 1 (docs/adr/0008):** every service module that declares
`spring.config.import: optional:configserver:...` MUST include
`org.springframework.cloud:spring-cloud-starter-config` in its `pom.xml`. Without it,
that import silently does nothing — Phase 0 shipped three services missing this
dependency and it went unnoticed until Phase 1 needed a real config-server-supplied
value. Add it to every new service's `pom.xml` from the start, not as an afterthought.

---

## Phase 0 — Foundation

**Status: complete.** `config-server`, `discovery-server`, and `api-gateway` exist,
build, and were verified running end-to-end. Redis was added in Phase 2 (cart-service);
the Kafka 3-broker cluster — the one piece originally deferred here — was built as part
of Phase 5, once order-service actually needed it (see that phase's section below and
`docs/adr/0013-kafka-replication-durability.md`). The prompt below is kept for
reference/history; there's nothing left to run it for.

```
Read implementation_plan.md and concepts.md at the repo root — this is the ShopSphere
learning project. Finish the remaining part of Phase 0 (Foundation): Kafka + Redis.
Everything else in Phase 0 is already done — do not recreate config-server,
discovery-server, api-gateway, the Maven parent pom, .env/.env.example/.gitignore, or
touch how Postgres is wired (it runs on the developer's native local install, port
5432 — see scripts.md and docs/adr/0003-postgres-native-install-for-local-dev.md; it is
NOT in docker-compose.yml).

Stack is fixed: Java 21, Spring Boot 3.2.5, Spring Cloud 2023.0.x, PostgreSQL (native,
already running), Redis, Kafka. Do not substitute MySQL or a different Spring Boot line.

Build:
- docker-compose.yml currently holds `services: {}` — add a 3-broker Kafka cluster
  (KRaft mode, no Zookeeper) and a Redis service to it. Nothing else needs to change in
  this file.
- Create the order-events topic (even though order-service doesn't exist yet — just the
  topic) with replication.factor=3, min.insync.replicas=2.
- Prove leader election works: kill the broker currently leading the topic's partition
  with the cluster under light produce load, and capture what happened to in-flight
  produces and how fast a new leader took over.
- Every credential/connection value added to docker-compose.yml must come from ${VAR}
  substitution against .env, never a literal — follow the existing convention.

Concepts to land (see plan §5 for what "done" means):
- Producer Architecture > Replication, Leader/Follower

Write an ADR at docs/adr/<next-free-number>-kafka-replication-durability.md (check
docs/adr/ for the next free number — Phase 0's earlier work already used 0001-0004)
justifying the min.insync.replicas=2 / replication.factor=3 choice against the latency
cost, per the plan's "senior assessment" bar for this phase. Confirm `docker compose up`
brings Kafka + Redis up cleanly before declaring Phase 0 fully done.
```

## Phase 1 — Catalog Service

**Status: complete.** Built, 9/9 tests passing, verified live end-to-end (registered
with Eureka, real HTTP calls against real Postgres). The prompt below is kept as the
historical record of what was asked for — see `implementation_plan.md`'s Phase 1
section and `docs/adr/0005` through `0008` for what actually shipped, including a real
gap found and fixed (the missing `spring-cloud-starter-config` dependency, now a
standing rule at the top of this file).

```
Read implementation_plan.md §3 Phase 1 and §5 for context — ShopSphere learning project,
building one concept at a time. Implement Phase 1 (catalog-service) only; Phase 0
(config-server on :8888, discovery-server/Eureka on :8761, api-gateway on :8081) already
exists, builds, and runs — do not recreate it, just start it and build against it.

Follow the conventions Phase 0 established:
- Add `<module>catalog-service</module>` to the root pom.xml; inherit the parent's
  Spring Boot/Spring Cloud BOM versions, don't redeclare them.
- Package base: com.shopsphere.catalogservice. Spring Boot main class:
  CatalogServiceApplication.
- server.port: 8082 (reserved in implementation_plan.md's port table — don't reuse
  8081/8761/8888 or guess a port).
- spring.application.name: catalog-service; pull shared config via
  spring.config.import: optional:configserver:http://localhost:8888, and register with
  Eureka (spring-cloud-starter-netflix-eureka-client) the same way api-gateway does.
- Add a catalog-service.yml (and catalog-service-local.yml if profile-specific values
  are needed) to config-server/config-repo/ for anything beyond what
  config-repo/application.yml already provides — don't hardcode Postgres connection
  details directly in catalog-service's own application.yml.
- Connect to the native Postgres install (port 5432, database catalog_db, credentials
  in .env as POSTGRES_ADMIN_USER/POSTGRES_ADMIN_PASSWORD) — this database already exists
  and was verified via scripts.md; don't create a new one or point at Docker Postgres
  (docker-compose.yml has no Postgres service).

Build catalog-service (Spring Boot, Spring Data JPA, Postgres):
- Product entity/repository with a faceted search endpoint (category + price range +
  in-stock) via a JPA Specification or @Query — this lands "Custom Queries."
- Deliberately reproduce the N+1 problem on an order-with-items-and-products read path
  (add a minimal Order/OrderItem model here if needed just to demonstrate it) — turn on
  Hibernate SQL statistics, write a test/log that shows the query count blow up with one
  query per item. Then fix it with @EntityGraph or a fetch-join and add a test asserting
  the query count drops to the expected fixed number. Keep both the "before" reproduction
  and the "after" fix visible in the commit history or test suite — don't just ship the
  fixed version with no evidence of the problem.
- @ConditionalOnProperty("catalog.search.engine", havingValue="elastic") wiring two
  interchangeable search beans (a JPA-backed one and a stub) — this must be a genuine
  conditional bean, not just @Profile.
- Keyset (seek) pagination on the product listing endpoint, not OFFSET-based.

Write docs/adr/<next-free-number>-catalog-pagination-strategy.md (check docs/adr/ for
the next free number — Phase 0 already used 0001-0004) comparing offset vs keyset
pagination cost at scale, and a short note/ADR on the N+1 fix. Don't consider this phase done until
the N+1 reproduction + fix are both demonstrable via tests, per the plan's traceability
table.
```

## Phase 2 — Cart Service

**Status: complete.** Built after Phase 3 (inventory-service) once Docker Desktop and
Redis were confirmed working — see `implementation_plan.md`'s Phase 2 section and
`docs/adr/0011` for what actually shipped, including the measured 12.3x throughput
number backing the ConcurrentHashMap-vs-single-lock claim. The prompt below is kept as
the historical record of what was asked for.

```
Read implementation_plan.md §3 Phase 2 and concepts.md — ShopSphere learning project.
Implement Phase 2 (cart-service) only; catalog-service and the Phase 0 infra already
exist.

Build cart-service:
- Redis-backed cart, fronted by a local ConcurrentHashMap<CartId, Cart> write-through
  cache.
- Concurrent add-to-cart correctness: write a test that fires concurrent add-to-cart
  requests at the same cart and proves no lost updates, using computeIfAbsent/compute on
  the ConcurrentHashMap (not an external synchronized block).

This phase's real deliverable is the ADR, not just the code: write
docs/adr/<next-free-number>-cart-concurrent-map-choice.md (check docs/adr/ for the next
free number) explaining, at the depth in concepts.md's
"HashMap Internals" section, why ConcurrentHashMap's per-bucket locking beats a
synchronized HashMap or Collections.synchronizedMap or Hashtable for this access
pattern — reference the bucket-level lock granularity specifically, not just "it's
thread-safe." If you can't explain why in those terms, re-read concepts.md before
writing the ADR.
```

## Phase 3 — Inventory Service

**Status: complete.** Was built ahead of Phase 2 at the time (Docker/Redis weren't
available yet), since inventory-service only needs Postgres and nothing here depends
on cart-service existing — Phase 2 has since been completed too. 18/18 tests passing,
verified live. See `implementation_plan.md`'s Phase 3 section and
`docs/adr/0009`/`docs/adr/0010` for what actually shipped, including a real
`@Version`-is-entity-wide bug found and fixed along the way. The prompt below is kept
as the historical record of what was asked for.

```
Read implementation_plan.md §3 Phase 3 — ShopSphere learning project. Implement Phase 3
(inventory-service) only; Phase 0-1 already exist (Phase 2/cart-service does not need
to exist first — nothing here depends on it).

Build inventory-service in this exact sequence, keeping each step's evidence (test or
log) even after you move to the next step:
1. Naive stock decrement: read-then-write, no locking. Write a load test firing
   concurrent orders against one SKU with limited stock and prove overselling happens
   (final stock count goes negative or sold > available).
2. Add a `synchronized` block around the in-process stock mutation. Re-run the same load
   test with multiple service instances (or simulate two instances against the same DB)
   and show this only fixes the single-instance case — cross-instance overselling still
   happens.
3. Real fix at the DB level: implement both a pessimistic option (SELECT ... FOR UPDATE)
   and an optimistic option (@Version column), pick one as the shipped behavior, and
   justify the isolation level used (READ_COMMITTED vs SERIALIZABLE) against Postgres's
   actual isolation semantics — Postgres can't produce a true dirty read even at its
   lowest isolation level, so document precisely what anomaly you can and can't
   reproduce here instead of claiming a dirty read that Postgres won't actually give you.
4. Add a ReentrantLock with tryLock(timeout) for a short-lived local "soft hold" cache
   used during checkout, and explain in a comment/ADR why this needed ReentrantLock's
   timed/interruptible acquisition instead of synchronized.

Write docs/adr/<next-free-number>-inventory-concurrency-control.md (check docs/adr/ for
the next free number) that explicitly states which fix was the real fix and why the
in-process synchronized block was a red herring for a
multi-instance deployment — this articulation is the actual pass/fail bar for this
phase, per the plan.
```

## Phase 4 — Pricing Service

**Status: complete.** 22/22 tests passing, verified live. Pure computation, no
persistence at all — the only phase so far with zero infra dependency. See
`implementation_plan.md`'s Phase 4 section and `docs/adr/0012` for what actually
shipped, including real code sketches of both broken alternatives. The prompt below is
kept as the historical record of what was asked for.

```
Read implementation_plan.md §3 Phase 4 — ShopSphere learning project. Implement Phase 4
(pricing-service) only; prior phases already exist.

Build pricing-service:
- DiscountStrategy interface + PercentageDiscountStrategy, FlatAmountDiscountStrategy,
  BogoDiscountStrategy — exactly one selected per cart at checkout.
- A PriceComponent decorator chain for add-ons: GiftWrapDecorator,
  ExtendedWarrantyDecorator, InsuranceDecorator — each independently stackable around a
  base price, verified by a test that stacks 2+ decorators and checks the combined price.

Write docs/adr/<next-free-number>-strategy-vs-decorator.md (check docs/adr/ for the
next free number) that doesn't just define the two patterns
but shows the concrete failure mode of swapping them here: what breaks if add-ons were
modeled as a Strategy (can only pick one at a time — can't combine gift-wrap + warranty)
and what breaks if discounts were modeled as Decorators (order-dependent stacking of
rules meant to be mutually exclusive). Use a real code sketch of the broken alternative
in the ADR, not just prose.
```

## Phase 5 — Order Service

**Status: complete.** Built, 10/10 tests passing, verified live end-to-end against the
full stack including a real 3-broker Kafka cluster — a real checkout completed through
every Saga step with its outbox event genuinely consumed off `order-events`, and a real
payment-decline compensation confirmed by re-reading inventory before/after. Every
bullet below has the test this phase's bar demanded: `OrderSagaOrchestratorTest`
(happy path, payment-decline compensation, partial-reservation-failure compensation —
each proving reverse-order release), `OrderAuditServiceTest` (REQUIRES_NEW survives a
forced rollback), `OrderEventPartitioningTest` (same-customer events land on the same
partition, against the real cluster), `CheckoutExecutorPolicyTest` (deterministic,
latch-based proof of bounded-saturation → `CallerRunsPolicy`, not a timing-based load
test), and `FulfillmentDispatchQueueTest` (priority ordering plus concurrent-producer
safety). See `implementation_plan.md`'s Phase 5 section and `docs/adr/0014` through
`0017` for what actually shipped. The prompt below is kept as the historical record of
what was asked for.

```
Read implementation_plan.md §3 Phase 5 — ShopSphere learning project. This is the
centerpiece phase; implement it fully, catalog/cart/pricing/inventory-service already
exist from prior phases.

Build order-service:
- OrderSagaOrchestrator as an explicit state machine (not framework saga magic) driving
  Reserve-Inventory -> Charge-Payment -> Create-Shipment, with reverse-order
  compensation on failure at any step. Payment/shipping services don't need to be fully
  built yet — stub their client calls, but the orchestrator's compensation logic and
  state transitions must be real and tested, including a test that fails mid-saga and
  asserts the compensations actually ran in reverse order.
- Propagation: the main order write is REQUIRED (default); a separate OrderAuditLog
  write uses REQUIRES_NEW specifically so it survives rollback of the main transaction.
  Write a test that forces the order transaction to roll back and asserts the audit row
  still exists.
- Transactional Outbox: order row + outbox_event row committed in one local transaction;
  a separate poller publishes to Kafka from the outbox table. This is the concrete
  mechanism for "no dual-write between Postgres and Kafka" — implement the poller, don't
  just leave a comment saying you would.
- Kafka producer config: acks=all, enable.idempotence=true, bounded retries with
  backoff.
- Partition the order-events topic by customerId. Write a test with two events from the
  same customer racing and prove they land on the same partition and process in send
  order.
- Checkout fan-out (parallel calls to catalog/pricing/inventory) via a bounded
  ThreadPoolExecutor (ArrayBlockingQueue + CallerRunsPolicy). Load test that floods it
  and shows graceful degradation (CallerRunsPolicy kicking in) instead of unbounded
  queue growth or OOM.
- An internal fulfillment-dispatch structure using PriorityQueue to surface expedited
  orders ahead of standard ones.

Write these ADRs, each with the actual trade-off reasoning (not just "we chose X"):
- docs/adr/0006-saga-orchestration-vs-choreography.md
- docs/adr/0007-outbox-pattern.md
- docs/adr/0008-executor-rejection-policy.md
- docs/adr/0009-priorityqueue-vs-treeset-for-dispatch.md

Don't mark this phase done until every bullet above has a passing test that specifically
proves the property claimed (rollback survival, ordering under a race, graceful
degradation under flood, reverse-order compensation) — "it compiles and the happy path
works" does not meet this phase's bar.
```

## Phase 6 — Payment Service

**Status: complete.** Built, 4/4 tests passing, verified live end-to-end — a real
checkout through order-service actually charged the real payment-service over the
network (confirmed by a real row in `payment_db`), and the CircuitBreaker's full
lifecycle (closed → opened after 5 real forced failures → half-open trial → closed
again) was exercised live by hand, matching the tuned thresholds exactly. See
`implementation_plan.md`'s Phase 6 section and `docs/adr/0018` for what actually
shipped, including a genuinely-reproduced Resilience4j surprise (`@Bulkhead(type =
THREADPOOL)` never throws synchronously on rejection). The prompt below is kept as the
historical record of what was asked for.

```
Read implementation_plan.md §3 Phase 6 — ShopSphere learning project. Implement Phase 6
(payment-service) only; order-service's saga orchestrator already calls a stub payment
client from Phase 5 — replace the stub with a real service.

Build payment-service:
- Resilience4j CircuitBreaker around the (simulated/mocked) external payment gateway
  call. Write a test that injects repeated failures, forces the breaker open, and proves
  the order saga receives a fast-fail response and triggers its compensation path
  instead of hanging or timing out slowly.
- Resilience4j Bulkhead isolating the payment-gateway thread pool from a separate
  fraud-check call's thread pool. Load test: make the fraud-check dependency slow and
  prove payment-gateway capacity is unaffected (still serves within normal latency).

Write docs/adr/0010-circuit-breaker-bulkhead-tuning.md documenting the specific
thresholds chosen (failure rate, wait duration in open state, bulkhead pool sizes) and
why, not just that the patterns were applied.
```

## Phase 7 — Shipping Service

**Status: complete.** Built, 7/7 tests passing, verified live end-to-end — a real
checkout now returns `PAYMENT_CHARGED` and completes to `COMPLETED` asynchronously a
moment later via a genuine Kafka round trip (a real `Shipment` row confirmed in
`shipping_db`), and the failure path was verified live too: a simulated carrier
outage exhausted retries, landed on the dead-letter-topic, emitted a business-level
failure event, and order-service compensated — releasing inventory and genuinely
refunding the payment (confirmed `REFUNDED` in `payment_db`). See
`implementation_plan.md`'s Phase 7 section and `docs/adr/0019` for what actually
shipped, including a genuinely-reproduced Kafka test-isolation bug (fixed by giving
the listener test its own throwaway topic). The prompt below is kept as the
historical record of what was asked for.

```
Read implementation_plan.md §3 Phase 7 — ShopSphere learning project. Implement Phase 7
(shipping-service) only; order-service's saga already has a stub shipping call to
replace.

Build shipping-service:
- @KafkaListener consuming shipment-request events, with explicit `concurrency`
  configured, a custom ErrorHandler, retry policy, and a dead-letter-topic for
  exhausted retries.
- Shipment creation as the final saga step; implement its compensation (cancel shipment)
  and wire it back into order-service's orchestrator from Phase 5 — this requires
  touching order-service to add the real (non-stub) call.

Write a short test that pushes a message the listener can't process, exhausts retries,
and asserts it lands on the dead-letter-topic rather than being silently dropped or
blocking the partition. Document the concurrency/retry/DLT config choices in
docs/adr/0011-kafka-listener-error-handling.md.
```

## Phase 8 — Notification Service

**Status: complete.** Built, all tests passing (idempotency, real Kafka round trip,
virtual-threads-vs-platform-pool benchmark), verified live end-to-end — 3 real JVM
instances run in the same consumer group, a genuine misconfiguration was caught and
fixed along the way (`concurrency=6` per instance starves 2 of 3 instances once run at
scale; the fix is sizing it to `partitions / instance count`), and a real
kill-one-instance exercise showed `CooperativeStickyAssignor` redistribute the dead
instance's partitions to the survivors from their last committed offset — no data
loss, no re-processing. The virtual-thread benchmark ran 3 times for a 5000-subscriber
I/O-bound fan-out and consistently showed a ~2.7-3.1x speedup over a bounded
200-thread platform pool. See `implementation_plan.md`'s Phase 8 section and
`docs/adr/0020` (consumer group/rebalancing), `docs/adr/0021` (manual ack + Redis
idempotency), `docs/adr/0022` (virtual threads benchmark), and `docs/adr/0023`
(choreography vs orchestration) for what actually shipped — the ADR numbers ended up
0020-0023, not the 0012-0014 the prompt below guessed at, since Phases 5-7 claimed more
ADR numbers than expected by the time this phase started. The prompt below is kept as
the historical record of what was asked for.

```
Read implementation_plan.md §3 Phase 8 — ShopSphere learning project. Implement Phase 8
(notification-service) only; prior phases already exist and are producing the events
this service will consume.

Build notification-service:
- Run 3 consumer instances in the same consumer group against order-events. Under a
  load test, scale one instance down mid-stream and capture the rebalance (log the
  partition reassignment). Configure and justify cooperative-sticky assignment over
  range/round-robin, explaining specifically why cooperative-sticky avoids the
  stop-the-world pause the other strategies have.
- Manual ack mode (AckMode.MANUAL): only ack after the notification is actually sent,
  with an idempotency key so a message redelivered after a crash-before-ack doesn't
  double-send. Write a test that simulates a crash between processing and acking, then
  redelivers, and proves no duplicate send occurs.
- @Async for low-priority fire-and-forget notifications vs a virtual-thread-per-task
  executor (Executors.newVirtualThreadPerTaskExecutor()) for a high-fan-out case (e.g.
  simulate a 100k-subscriber blast against a slow mocked downstream). Actually benchmark
  platform-thread-pool vs virtual-thread throughput on this I/O-bound workload and put
  real numbers in the write-up, not a guess.

Write:
- docs/adr/0012-consumer-rebalance-strategy.md
- docs/adr/0013-virtual-threads-vs-platform-threads.md (with the benchmark numbers)
- docs/adr/0014-choreography-vs-orchestration.md — explicitly contrasting this service's
  event-choreography style against order-service's saga orchestration from Phase 5, and
  where the line between the two styles is drawn in this system.
```

## Phase 9 — Bulk Import Service

**Status: complete.** Built, all tests passing (naive-vs-streaming OOM reproduction,
drop-folder ingestion, upload endpoint, memory-mapped-vs-sequential export benchmark),
verified live end-to-end — a real ~120MB/2M-row CSV genuinely OOMs
`NaiveBulkCsvReader` in a constrained (`-Xmx128m`) forked JVM while
`StreamingBulkCsvReader`'s bounded-queue backpressured reader succeeds on the
identical file/heap. Two genuine bugs were caught and fixed during live
verification, not just described: a `WatchService`/`ENTRY_CREATE` race where the
drop-folder watcher copied a file before its writer finished flushing (fixed with a
size-stability poll), and a Windows-specific `FileSystemException` reopening a file
with a still-live `MappedByteBuffer` from a prior call (fixed with unique per-run
filenames). The order-history export benchmark showed memory-mapping's real advantage
is ~230-250x for genuine random access vs only ~2.5-2.8x for purely sequential writes
— a more nuanced result than the initial hypothesis, confirmed by real measurement.
See `implementation_plan.md`'s Phase 9 section and `docs/adr/0024`
(streaming/backpressure + both bugs) and `docs/adr/0025` (memory-mapped vs sequential,
with the real numbers) for what actually shipped — the ADR numbers ended up 0024-0025,
not the 0015-0016 the prompt below guessed at. The prompt below is kept as the
historical record of what was asked for.

```
Read implementation_plan.md §3 Phase 9 — ShopSphere learning project. Implement Phase 9
(bulk-import-service) only.

Build bulk-import-service for merchant bulk product uploads (target: multi-GB CSV):
- First implement the naive version using Files.readAllLines() (or equivalent
  whole-file load). Demonstrate it failing (OutOfMemoryError or clearly excessive heap
  use) on a large generated test file — keep this as a documented "before" state
  (test marked accordingly, or a note in the ADR), don't just skip straight to the fix.
- Rewrite using BufferedReader line-by-line streaming with backpressure into whatever
  downstream sink batch-service (Phase 10) will eventually read from.
- Drop-folder ingestion using java.nio.file.WatchService plus FileChannel for the actual
  file move/copy, instead of blocking java.io streams.
- A large order-history export feature (order-service can supply the data via a stub
  query if it's not fully built out yet) built on MappedByteBuffer for fast
  random-access writes, benchmarked against a plain sequential buffered write.

Write docs/adr/0015-streaming-vs-inmemory-ingestion.md (include the OOM reproduction
evidence) and docs/adr/0016-memory-mapped-vs-sequential-export.md with the actual
benchmark numbers and a clear statement of when memory-mapping wins (large random
access) vs when it's unnecessary complexity (sequential write already saturates disk
I/O) — don't default to "NIO is faster," prove it or disprove it with the benchmark.
```

## Phase 10 — Batch Service

**Status: complete.** Built, all tests passing (chunk-restart proof, partitioning
benchmark, 500k-row price-update throughput, real Kafka trigger), verified live
end-to-end — three real datasources (`batch_db` primary, plus deliberate read-only
connections into order-service's `order_db` and bulk-import-service's
`bulk_import_db`, a documented exception to this project's usual
one-database-per-service rule), a genuinely reproduced chunk-level restart (a poison
row fails chunk 2 of 3, chunk 1's rows stay committed, and re-launching with identical
job parameters resumes without reprocessing them), and a real measured partitioning
speedup (2062ms single-threaded vs 594ms with 4-way order-id-range partitioning on 300
orders — "region" was substituted with ID-range partitioning since `orders` has no
region column). The bulk price-update job chunked-batch-wrote 500,000 rows in ~34s
into batch-service's own `product_price_snapshot` table, not catalog-service's real
catalog — that write boundary was a deliberate scope decision, not an oversight. A
real message produced directly to the Kafka broker's `end-of-day-events` topic
correctly triggered the settlement Job end to end; a cron fallback exists but is off
by default so the two trigger paths stay distinguishable. See
`implementation_plan.md`'s Phase 10 section and `docs/adr/0026` (batch architecture,
cross-service datasources, restart semantics) and `docs/adr/0027` (partitioning
benchmark, event-driven vs cron trigger) for what actually shipped — the ADR numbers
ended up 0026-0027, not the 0017 the prompt below guessed at. The prompt below is
kept as the historical record of what was asked for.

```
Read implementation_plan.md §3 Phase 10 — ShopSphere learning project. Implement Phase
10 (batch-service, Spring Batch) only; order-service and bulk-import-service already
exist.

Build batch-service:
- Nightly settlement Job: JdbcCursorItemReader over orders -> ItemProcessor (aggregation
  + tax calc) -> ItemWriter (settlement table + report file), as a standard chunk-
  oriented step. Tune and record the chunk size chosen and why.
- Prove chunk-level transaction boundaries: inject a failure partway through a chunk and
  show only that chunk rolls back, and that the job restarts from the last committed
  chunk rather than from scratch.
- Partition the settlement step by region, each partition on its own TaskExecutor
  thread, and measure wall-clock time vs the single-threaded version on a realistic data
  volume — put the actual before/after numbers in the write-up.
- Bulk price-update job consuming the CSV ingested by bulk-import-service (Phase 9),
  updating millions of SKU rows via chunked batch writes (not one JPA save() per row).
- Event-driven trigger: a Kafka EndOfDayEvent launches the settlement Job via
  JobLauncher, replacing/alongside a cron trigger — show both trigger paths exist and
  which one is authoritative.

Write docs/adr/0017-batch-partitioning-and-triggering.md covering the partitioning
strategy, the measured parallel-vs-serial numbers, and the event-driven vs cron trigger
decision.
```

## Phase 11 — Cross-cutting senior-engineering artifacts

**Status: complete.** All three artifacts produced, and the two that called for real
exercises actually ran them, not hypothetically. `docs/system-design.md` cites
specific real numbers from Phases 0-10 (e.g. the 12.3x ConcurrentHashMap speedup,
the 60/60 Kafka broker-kill recovery, the 2062ms→594ms partitioning benchmark), not
generic trade-off essays. `docs/engineering-practices/debugging-playbook.md` was
exercised against a real regression deliberately reintroduced into
`InventoryController` (wired to `decrementNaive` instead of `decrementPessimistic`)
on a throwaway branch — the investigation hit a real dead end (the first
reproduction attempt passed even with the bug present, because
`SkuAdmissionGate`'s JVM-local lock masked it within one instance) before a
cross-instance test genuinely reproduced 10/10 oversell where ≤5 should succeed;
fixed, and given a new regression test that itself needed a mid-flight fix once it
surfaced a real `@Transactional`-proxy gotcha.
`docs/runbooks/incident-kafka-consumer-lag.md` is a real incident: a poison-pill
message produced against the live stack genuinely stalled a partition of
notification-service's consumer group — silently, with no further errors once
Spring Boot's default retry count exhausted — mitigated live via a manual offset
seek, then permanently fixed by adding real retry+DLT handling (mirroring
shipping-service's docs/adr/0019), verified live end to end including a second real
bug (an `AckMode` regression) the existing test suite caught in the first version of
that fix. See `implementation_plan.md`'s Phase 11 section for the artifact list; the
prompt below is kept as the historical record of what was asked for.

```
Read implementation_plan.md §3 Phase 11 and §5 — ShopSphere learning project. All
services from Phases 0-10 already exist. This phase produces documentation artifacts
about the system as a whole, not new services — but they must be grounded in what was
actually built, not generic advice.

Produce:
- docs/system-design.md: trade-off analysis (orchestration vs choreography as actually
  used across order-service and notification-service, sync vs async checkout, consistency-
  vs-availability calls made per service) and scalability thinking (which services scale
  horizontally with zero coordination — catalog, notification — vs which need partition-
  key discipline — order, inventory — vs inventory's authoritative stock count being a
  deliberate single logical bottleneck). Reference the actual ADRs from Phases 0-10
  rather than restating them.
- docs/engineering-practices/debugging-playbook.md: write the playbook (reproduce ->
  isolate -> hypothesize -> instrument -> fix -> regression test), then actually use it —
  reintroduce a race condition into inventory-service on a branch, and write up the real
  investigation notes as the worked example, following the playbook's own steps in order.
  Fix it and add the regression test the playbook calls for.
- docs/runbooks/incident-kafka-consumer-lag.md: run a real simulated incident against the
  live docker-compose stack — publish a poison-pill message onto order-events that a
  consumer can't process, watch consumer lag spike, and write the runbook as an actual
  incident timeline (detection, triage, mitigation via DLT reroute, resolution,
  postmortem with root cause and follow-up actions) based on what really happened when
  you ran it, not a hypothetical.

Do not write these as generic best-practice essays — every claim in them should trace to
something observable in this specific repo (an ADR, a test, a metric, a log line from
the simulated incident).
```
