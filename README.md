# ShopSphere

A learning-by-building e-commerce microservices platform — each service exists to give
one concrete, production-shaped implementation of a specific Spring Boot / Kafka /
concurrency / batch concept, rather than a toy demo. The full concept-to-service map
lives in [implementation_plan.md](implementation_plan.md); this file covers the
platform itself — what it is, how it's wired, and how to run it.

**Status: Phase 0 (Foundation) complete; Phases 1-11 (catalog-service, cart-service,
inventory-service, pricing-service, order-service, payment-service, shipping-service,
notification-service, bulk-import-service, batch-service, cross-cutting
senior-engineering artifacts) complete. `shopsphere-ui` (the Angular frontend,
[ui-implementation-plan.md](ui-implementation-plan.md)) has Phase F0 (workspace, shell,
HTTP interceptor chain) and Phase F1 (catalog browse/search) complete — see §7 below.**
`config-server`, `discovery-server`, `api-gateway`, `catalog-service`,
`inventory-service`, `cart-service`, `pricing-service`, `order-service`,
`payment-service`, `shipping-service`, `notification-service`, `bulk-import-service`,
and `batch-service` exist, build, and have been verified running together end-to-end
(13 services + Redis + a 3-broker Kafka cluster, all live). Docker
Desktop is now installed and working (WSL2 had to be installed manually after the
Store-based `wsl --install` path repeatedly failed — see the note in §3 if you hit the
same thing). Phase 3 was originally built ahead of Phase 2 while Docker wasn't
available yet; Phase 2 (cart-service) followed once Redis was available; Phase 4
(pricing-service) is pure computation with no persistence, so it had no infra
dependency at all. **Phase 5 closed out Phase 0's one remaining piece, Kafka** — a
3-broker KRaft cluster in `docker-compose.yml`, brought up specifically because
order-service's checkout Saga needed it: a transactional outbox publishes
`order-events` (partitioned by `customerId`, `acks=all` + idempotent producer), and the
replication/durability guarantee was proven live by killing a broker mid-produce and
confirming zero message loss (see [docs/adr/0013](docs/adr/0013-kafka-replication-durability.md)).
**Phase 6** replaced order-service's in-process payment stub with a real
`payment-service`: a simulated gateway behind a Resilience4j `CircuitBreaker`, plus a
fraud-check call isolated from the gateway call by two separate `ThreadPoolBulkhead`s —
both proven live (the circuit genuinely opened after 5 real forced-failure calls, then
recovered via a half-open trial; see
[docs/adr/0018](docs/adr/0018-circuit-breaker-bulkhead-tuning.md)). **Phase 7** made
shipment creation the Saga's first genuinely asynchronous step: order-service now
returns from checkout at `PAYMENT_CHARGED` and requests shipment over Kafka;
shipping-service's `@KafkaListener` (explicit concurrency, exponential-backoff retry, a
dead-letter-topic, and a distinct business-level failure event so a DLT publish alone
doesn't leave order-service in the dark) creates the shipment and reports back, and
order-service either completes the order or compensates — releasing inventory **and
now genuinely refunding the payment** — reacting to that report. Proven live end to
end, including the failure/refund path (see
[docs/adr/0019](docs/adr/0019-async-shipment-step-and-kafka-listener-error-handling.md)).
**Phase 8** added `notification-service`: an independent consumer group reacting to
`order-events` **by choreography**, not orchestration — order-service has no idea it
exists (see [docs/adr/0023](docs/adr/0023-choreography-for-notification-service.md)).
It uses `CooperativeStickyAssignor` (no stop-the-world rebalance pause) and manual
acknowledgement gated on a genuine send, backed by a Redis `SETNX`-style idempotency
claim so a redelivered message never double-sends (see
[docs/adr/0021](docs/adr/0021-manual-ack-and-redis-backed-notification-idempotency.md)).
The 3-instance consumer-group rebalance was proven live — including a real
misconfiguration caught along the way (`concurrency=6` per instance, correct for one
instance but starving two of three instances of any partition once run at scale) and
its fix, plus a real kill-one-instance exercise showing the survivors picking up the
dead instance's partitions from their last committed offset (see
[docs/adr/0020](docs/adr/0020-notification-consumer-group-and-cooperative-sticky-rebalancing.md)).
A `MarketingBlastService` benchmarks Java 21 virtual threads against a bounded
platform-thread pool on real, measured numbers (~3x faster for a 5000-subscriber,
I/O-bound fan-out — see
[docs/adr/0022](docs/adr/0022-virtual-threads-vs-platform-thread-pool-for-marketing-blast.md)).
**Phase 9** added `bulk-import-service`: a deliberately-bad `Files.readAllLines()`
CSV reader that genuinely throws `OutOfMemoryError` on a large file under a
constrained heap, replaced by a `BufferedReader`-based streaming reader with real
backpressure (a bounded queue between the reader and writer threads) into a staging
table — the same file, same constrained heap, processed successfully by the streaming
version where the naive one crashed (see
[docs/adr/0024](docs/adr/0024-streaming-vs-in-memory-bulk-csv-ingestion.md)). A
drop-folder watcher (`WatchService` + `FileChannel`) picks up files with no HTTP call
needed — live verification caught a real race (a file copied before its writer
finished flushing) and it's now fixed with a size-stability check. An order-history
export benchmark compares `MappedByteBuffer` against a plain sequential buffered write
under both sequential and genuinely random access patterns, with real measured numbers
showing memory-mapping's advantage is roughly two orders of magnitude larger for
random access than for sequential writes (see
[docs/adr/0025](docs/adr/0025-memory-mapped-vs-sequential-order-history-export.md)) —
live verification also caught a genuine Windows-specific bug (a file with a still-live
`MappedByteBuffer` can't be reopened) and it's now fixed with unique per-run filenames.
**Phase 10** added `batch-service`: a chunk-oriented Spring Batch settlement Job
reading order-service's `orders` directly through a deliberate, documented read-only
secondary datasource (docs/adr/0026) — a real chunk-level failure (a deterministic
poison-row sentinel) commits everything before it, and restarting with identical Job
parameters resumes from the last committed chunk rather than reprocessing from
scratch, proven live. An order-id-range-partitioned version of the same step (Spring
Batch's standard substitute for "partition by region," since `orders` has no region
column — see docs/adr/0027) is measurably faster: 2062ms single-threaded vs 594ms with
4-way partitioning on 300 orders, real numbers. A bulk price-update Job applies a
chunked JDBC batch write across 500,000 synthetic staged rows (bulk-import-service's
Phase 9 staging table) in ~34s — large-volume updates, not one row at a time. A real
Kafka `EndOfDayEvent` is the authoritative trigger (a cron fallback exists but is off
by default, deliberately, so the two trigger paths stay distinguishable); a real
message produced directly to the broker was confirmed live to launch the settlement
Job end to end.
**Phase 11** produced three cross-cutting artifacts, not a new service:
[docs/system-design.md](docs/system-design.md) (trade-off analysis and scalability
thinking, citing specific ADRs and real measured numbers, not restating them);
[docs/engineering-practices/debugging-playbook.md](docs/engineering-practices/debugging-playbook.md),
written and then genuinely exercised — a real regression (`InventoryController`
wired to the wrong `InventoryService` decrement method) was reintroduced on a
throwaway branch, investigated by actually following the playbook's own six steps
(including a real dead end: the first reproduction attempt passed even with the bug
present, because `SkuAdmissionGate`'s per-instance lock masked it), fixed, and given
a new regression test (`InventoryControllerConcurrencyTest`) that itself needed a
mid-flight fix once it surfaced a `@Transactional`-proxy gotcha; and
[docs/runbooks/incident-kafka-consumer-lag.md](docs/runbooks/incident-kafka-consumer-lag.md),
a real poison-pill message produced against the live stack that genuinely stalled a
partition of `notification-service`'s consumer group (silently — no further errors
once the default retry count exhausted, only visible via `LAG`), mitigated live via a
manual offset seek, and permanently fixed by adding the retry+DLT handling
shipping-service already had (docs/adr/0019) — verified live end to end, including a
second real bug the existing test suite caught in the first version of that fix
(a hand-built container factory silently reverting `AckMode` away from
`MANUAL_IMMEDIATE`).

> **This file is updated after every phase is implemented.** If you're reading this to
> understand "what currently exists and runs," this section and §3/§4 below are the
> source of truth — `implementation_plan.md` describes the target end-state, not
> necessarily what's built today.

---

## 1. Architecture

```
                          ┌───────────────────┐
                          │  config-server      │  :8888  (Spring Cloud Config,
                          └───────────────────┘          native/file-backed)
                                   ▲
                          ┌───────────────────┐
                          │  discovery-server   │  :8761  (Eureka registry)
                          └───────────────────┘
                                   ▲
                          ┌───────────────────┐
              client ───► │  api-gateway        │  :8081  (Spring Cloud Gateway,
                          └───────────────────┘          reactive, discovery-locator
                                   │                       routing)
                     ┌─────────────┼─────────────┬───────────────┐
                     ▼             ▼             ▼               ▼
             catalog-service  cart-service  pricing-service  inventory-service
               ✅ (Phase 1)   ✅ (Phase 2)   ✅ (Phase 4)        ✅ (Phase 3)
                     │             │             │               │
                     └──────┬──────┴──────┬──────┴───────┬───────┘
                            ▼             ▼               ▼
                      order-service ──► payment-service ──► shipping-service
                    ✅ (Phase 5, Saga    ✅ (Phase 6, Circuit    ✅ (Phase 7, the
                       orchestrator)        Breaker + Bulkhead)     Saga's first async
                                                                     step — @KafkaListener,
                                                                     retry+DLT+refund)
                            │
                      Kafka (3-broker KRaft, ✅): order-events, shipment-requests,
                            │                     shipment-events (+ their DLTs)
                      ┌─────┴──────┐
                      ▼            ▼
            notification-service  batch-service (Spring Batch, event-triggered)
              ✅ (Phase 8,               ▲          ✅ (Phase 10, chunk/partition/
               choreography)      bulk-import-service    restart, event-driven trigger)
                                    ✅ (Phase 9, streaming CSV ingestion,
                                       drop-folder watcher, mmap export)
```

Every box other than config-server/discovery-server/api-gateway is its own deployable
Spring Boot module with its own Postgres database (except `cart-service` and
`notification-service`, which use Redis instead — no relational DB — and
`pricing-service`, which is stateless: pure computation given the inputs in each
request, nothing to persist). See
[implementation_plan.md §2](implementation_plan.md#2-service-map) for the full picture
and §3 for the phase-by-phase build order.

**Why this shape:** config-server and discovery-server exist so every later service can
start with zero hardcoded peer addresses — a service finds Postgres/Kafka/Redis
connection details from config-server and finds *other services* through Eureka, not
through baked-in hostnames. The gateway is the single entry point so a client never
needs to know which service owns which path.

---

## 2. Assumptions

- **OS:** Windows 11, developed and run locally (no CI/cloud deployment target — this
  is a learning project, not a shipped product).
- **Java 21** (LTS) — required specifically for virtual threads, used in Phase 8
  (`notification-service`'s `MarketingBlastService` — see
  [docs/adr/0022](docs/adr/0022-virtual-threads-vs-platform-thread-pool-for-marketing-blast.md)).
- **Spring Boot 3.2.5**, **Spring Cloud 2023.0.3** — pinned in the parent `pom.xml`;
  every module inherits these, don't override per-module.
- **Maven** multi-module build (not Gradle) — a deliberate, simple choice; see root
  `pom.xml` for the module list and
  [docs/adr/0001-maven-multi-module-build.md](docs/adr/0001-maven-multi-module-build.md).
- **PostgreSQL**, not MySQL — chosen for closer-to-real isolation-level/locking
  semantics needed by the concurrency exercises in Phase 3 and the transactional
  outbox pattern in Phase 5 (order-service's `outbox_event` table).
- **Postgres runs on your native local install**, not in Docker — deliberately, because
  the native instance was already set up and populated via `scripts.md` before Docker
  Compose's Postgres service was introduced; `docker-compose.yml` only ever grew Redis
  and Kafka, never Postgres. See
  [docs/adr/0003-postgres-native-install-for-local-dev.md](docs/adr/0003-postgres-native-install-for-local-dev.md).
- **Docker Desktop is installed and working** on this machine (needed WSL2, which had
  to be installed manually — see §3). Redis and a 3-broker Kafka (KRaft mode) cluster
  both run via `docker-compose.yml` (`docker compose up -d redis kafka-1 kafka-2
  kafka-3`) — Redis for cart-service, Kafka for order-service's and shipping-service's
  transactional outboxes.
- **One database per service**, one shared admin login (`shopsphere_admin`) — true
  microservice data isolation rather than one shared schema.
- **Credentials never live in committed files.** They're in a git-ignored `.env` — see
  §3 below before you go looking for a username/password anywhere else.
- **Schema is owned by Flyway migrations, not Hibernate `ddl-auto`**, starting with
  catalog-service (`ddl-auto: validate` only). See
  [docs/adr/0005-flyway-over-hibernate-ddl-auto.md](docs/adr/0005-flyway-over-hibernate-ddl-auto.md).
- **Every service module needs `spring-cloud-starter-config`** if it declares
  `spring.config.import: optional:configserver:...` — without it, that import is a
  silent no-op. This was missing from every Phase 0 service and wasn't caught until
  Phase 1 needed a real config-server-supplied value. See
  [docs/adr/0008-config-client-dependency-gap.md](docs/adr/0008-config-client-dependency-gap.md).

---

## 3. Important things every contributor should know

- **Where credentials live:** `.env` at the repo root (git-ignored — copy `.env.example`
  if you need to recreate it). Currently: `POSTGRES_HOST=localhost`,
  `POSTGRES_PORT=5432` (native install), `POSTGRES_ADMIN_USER=shopsphere_admin`,
  `POSTGRES_ADMIN_PASSWORD=<see .env — not written here on purpose>`. Never put a real
  credential value into any `.md` file, ADR, `application.yml`, or commit — only `.env`.
- **How the databases were created:** via `scripts.md`, run once against the native
  Postgres install (not from `docker-compose.yml`, which currently has no Postgres
  service). If you ever need to recreate them, that file has the exact DDL/DML.
- **Config-server is file-backed, not Git-backed.** `config-server/config-repo/*.yml`
  is a plain folder on disk (`native` Spring profile) — a deliberate local-dev
  simplification. A real production config-server would back onto a Git repository
  instead; don't copy the `native` approach into a "how would this run in prod" answer.
  See [docs/adr/0002-config-server-native-profile.md](docs/adr/0002-config-server-native-profile.md).
- **Port map** — see [implementation_plan.md](implementation_plan.md#local-port-assignments)
  for the full reserved list (services not yet built already have a port reserved so
  nothing collides later). Notably: **api-gateway is on 8081, not 8080** — 8080 was
  already occupied by an unrelated process on this machine.
- **Discovery server's self-preservation is disabled.** That's correct for a single-node
  local registry (fast eviction of stale instances on restart) and **wrong** for a real
  deployment, where self-preservation is what protects the registry from evicting
  healthy nodes during a network partition. If this project ever gets a "prod profile"
  discussion, that's a flag to change. See
  [docs/adr/0004-eureka-single-node-self-preservation.md](docs/adr/0004-eureka-single-node-self-preservation.md).
- **The gateway's routing is still 100% discovery-locator auto-routing**
  (`/<service-id>/**`, e.g. `/catalog-service/**`) even now that catalog-service exists
  — explicit routes with `StripPrefix` filters for a clean public path
  (`/api/catalog/**`) haven't been added yet. Not a Phase 1 concept-checklist item, just
  known follow-up; don't assume it's done.
- **Kafka is a 3-broker KRaft cluster (no ZooKeeper), `apache/kafka:3.7.0`** — not
  `bitnami/kafka`, which no longer resolves. No persistent volumes (a deliberate local-dev
  tradeoff — a `docker compose down` loses topic data, `docker compose stop`/`start`
  doesn't). Replication factor 3 / `min.insync.replicas=2` on `order-events` was proven
  live: 60 messages produced with a broker killed mid-stream, zero producer errors,
  60/60 consumed after leader failover. See
  [docs/adr/0013](docs/adr/0013-kafka-replication-durability.md).
- **`demo_orders`/`demo_order_items` in catalog_db and the `/api/demo/orders/**`
  endpoint remain a throwaway N+1-exercise harness, unrelated to order-service's real
  `orders` table in its own `order_db`** — see the package-info in `catalog-service`'s
  `orderdemo` package.
- **order-service's checkout Saga is orchestrated code, not a saga framework** —
  `OrderSagaOrchestrator.checkout` calls pricing-service, inventory-service,
  payment-service, and a still-stubbed shipping client in sequence, persisting each
  state transition as its own short local transaction, and compensates (releases
  reserved inventory, in reverse order) on any failure past the point the order row
  exists — including a payment-service infrastructure failure (bulkhead full, circuit
  open, gateway call failed), not just a business decline. See
  [docs/adr/0014](docs/adr/0014-saga-orchestration.md).
- **Payment and shipping are in-process stubs, not real services** — out of scope for
  Phase 5, whose exercise is the Saga/outbox/Kafka mechanics. `PaymentClient` declines
  deterministically at or above `100000.00` (a sentinel, not a flaky random failure) so
  the compensation path has a real, reproducible test; shipping always succeeds.
- **The checkout endpoint runs through a bounded `ThreadPoolExecutor`
  (`CallerRunsPolicy`)**, not directly on the request thread — a burst of concurrent
  checkouts beyond the pool + queue capacity runs the excess request's Saga
  synchronously on the calling (Tomcat) thread instead of failing fast, throttling load
  against inventory-service/pricing-service. See
  [docs/adr/0016](docs/adr/0016-checkout-executor-policy.md).
- **Every completed order — expedited or not — lands in a `FulfillmentDispatchQueue`**,
  a `PriorityBlockingQueue` that always surfaces expedited orders before standard ones
  (FIFO within each tier). In-memory only; a service restart loses whatever's queued.
  See [docs/adr/0017](docs/adr/0017-fulfillment-dispatch-priority-queue.md).
- **`OrderController.getById` must use `OrderRepository.findWithItemsById`
  (`@EntityGraph`), never the inherited `findById`** — the same `open-in-view: false` +
  lazy-collection trap ADR 0007 first hit in catalog-service reappeared here: a plain
  `findById` followed by touching `order.getItems()` outside a transaction throws
  `LazyInitializationException`. Caught live while verifying Phase 5 against the real
  running stack, not by a test alone — fixed the same way, with the same technique.
- **payment-service's fraud-check and gateway calls each get their own `ThreadPoolBulkhead`**
  (`fraudCheck`: 2 threads + queue 2; `paymentGateway`: 4 threads + queue 4) — a slow
  fraud-check vendor can never starve gateway capacity, because they don't share a
  pool. See [docs/adr/0018](docs/adr/0018-circuit-breaker-bulkhead-tuning.md).
- **Resilience4j's `@Bulkhead(type = THREADPOOL)` never throws synchronously on
  rejection** — it always returns a `CompletableFuture`, already completed
  exceptionally with `BulkheadFullException` if rejected. A first draft of
  `PaymentGatewayBulkheadIsolationTest` assumed a direct throw and saw 6/6 calls
  "accepted" with nothing ever rejected; the fix was checking
  `future.isCompletedExceptionally()` immediately rather than expecting a synchronous
  exception. Documented in ADR 0018 as a real, reproduced surprise, not a hypothetical.
- **A business decline is a normal 200 response, never an exception** — only genuine
  infrastructure failures (bulkhead full → 429, circuit open → 503, gateway call
  itself failed → 502) are errors from payment-service's perspective, and
  order-service's Saga must compensate on *any* of them, not just on `approved=false`.
- **`POST /api/orders/checkout` no longer returns `COMPLETED`** — as of Phase 7,
  shipment creation is asynchronous (a `@KafkaListener`, not a synchronous call), so
  the response reflects `PAYMENT_CHARGED`. Poll `GET /api/orders/{id}` to observe the
  order reach `COMPLETED` (or `CANCELLED`, if shipment creation ultimately fails and
  the payment gets refunded). See [docs/adr/0019](docs/adr/0019-async-shipment-step-and-kafka-listener-error-handling.md).
- **A shipment request's dead-letter-topic publish and its business-failure event are
  two separate things, both required** — shipping-service's `ShipmentRequestListener`
  publishes the poison message to `shipment-requests.DLT` (ops-level recovery) *and*
  emits a `SHIPMENT_FAILED` event to `shipment-events` (what actually drives
  order-service's compensation). Without the second one, an order would sit at
  `PAYMENT_CHARGED` forever — charged, but never fulfilled or refunded.
- **A shipment-request test against the real, long-lived `shipment-events` topic with
  a shared, fixed consumer group id is unreliable under a full test-suite run** — a
  *different*, simultaneously-cached Spring test context (with an unmocked, real
  `PaymentClient`) can end up as the group member Kafka assigns the message to,
  silently processing it with the wrong dependencies. `OrderShipmentEventListenerTest`
  uses a dedicated throwaway topic instead (created/deleted per test run, same
  convention as `OrderEventPartitioningTest`) — genuinely reproduced, not a
  hypothetical; see docs/adr/0019.
- **notification-service's `notification.kafka.listener.concurrency` defaults to `6`
  (matching `order-events`' partition count) — correct for a single instance, wrong
  once you run more than one.** Running N instances in the same consumer group needs
  `concurrency` tuned down to `6 / N`, or most listener threads across the fleet sit
  permanently idle. Genuinely hit this running 3 instances all left at `6`: all 6
  partitions landed on the first-started instance, and the other two never got any —
  not a bug, just 18 competing consumers for 6 partitions. See
  [docs/adr/0020](docs/adr/0020-notification-consumer-group-and-cooperative-sticky-rebalancing.md).
- **A `kafka-consumer-groups.sh --describe`'s `CLIENT-ID` column is not unique across
  instances sharing a consumer group** — each JVM numbers its own listener threads
  starting from 1 independently, so `consumer-notification-service-1` from instance A
  looks identical to instance B's own thread of the same name. Only the full
  `memberId` (client-id + broker-assigned UUID) or each instance's own log actually
  distinguishes them. See docs/adr/0020.
- **notification-service's customer-facing send and its "ops channel" ping are two
  separate notifications with different guarantees, not one send done two ways** — the
  customer email is synchronous and gates the Kafka ack (idempotent via a Redis
  `SETNX`-style claim); the ops-channel ping is `@Async` fire-and-forget on Spring's
  plain default executor and is not part of the ack/idempotency guarantee at all. See
  [docs/adr/0021](docs/adr/0021-manual-ack-and-redis-backed-notification-idempotency.md).
- **notification-service's `order-events` listener now has real retry + dead-letter-topic
  handling** (`OrderEventKafkaConsumerConfig`), added after a live-simulated incident
  showed it previously had none — a poison-pill message exhausted Spring Boot's
  default bounded retry and then silently stalled its partition forever, with no
  further errors logged. See
  [docs/runbooks/incident-kafka-consumer-lag.md](docs/runbooks/incident-kafka-consumer-lag.md).
  A hand-built `ConcurrentKafkaListenerContainerFactory` does **not** automatically
  inherit `spring.kafka.listener.ack-mode` from config the way the autoconfigured
  default factory does — it must be set explicitly
  (`ContainerProperties.AckMode.MANUAL_IMMEDIATE`), or the manual-ack guarantee
  (docs/adr/0021) silently reverts to batch auto-ack. Caught by the existing test
  suite, not by inspection.
- **`NaiveBulkCsvReader` (bulk-import-service) is never wired to an HTTP endpoint —
  it exists only to be proven `OutOfMemoryError`-prone by a test.** Exposing a
  guaranteed-OOM code path in a running service would be a genuine self-inflicted
  denial of service. Real uploads always go through `StreamingBulkCsvReader`'s
  bounded-queue, backpressured path. See
  [docs/adr/0024](docs/adr/0024-streaming-vs-in-memory-bulk-csv-ingestion.md).
- **bulk-import-service's drop-folder watcher waits for a file's size to stop
  changing before moving/importing it — a real race was caught live**: `WatchService`'s
  `ENTRY_CREATE` fires the instant a file's directory entry appears, not once its
  writer has finished flushing content; a file dropped via a shell redirect was once
  copied while still empty. See docs/adr/0024.
- **bulk-import-service's order-history export benchmark uses a unique filename per
  call, not just per `rowCount` — a real Windows-specific bug was caught live**: on
  Windows, reopening a file that still has a live `MappedByteBuffer` referencing it
  (standard Java has no explicit unmap) throws `FileSystemException`. See
  [docs/adr/0025](docs/adr/0025-memory-mapped-vs-sequential-order-history-export.md).
- **batch-service reads order-service's `order_db` and bulk-import-service's
  `bulk_import_db` directly, through two read-only secondary `DataSource` beans — a
  deliberate, documented exception to this project's usual one-database-per-service
  isolation, never the other way around.** batch-service never writes to either; its
  own domain output (settlement, product_price_snapshot) stays in its own `batch_db`.
  See [docs/adr/0026](docs/adr/0026-batch-architecture-cross-service-datasources-and-restart-semantics.md).
- **`spring.batch.job.enabled: false` is required** — Spring Boot auto-runs every
  discovered Spring Batch `Job` on startup otherwise, which would launch the
  settlement/price-update jobs the instant the service boots rather than only when a
  Kafka event, cron fallback, or manual REST call actually asks for it.
- **The settlement Jobs deliberately don't use a `RunIdIncrementer`** — the
  date/settlement-run job parameters ARE the identity, which is what makes
  restart-after-failure possible at all (an incrementer would make every launch a new
  `JobInstance`, and a failed one could never be resumed). The bulk price-update Job
  is the opposite: every launch is meant to be a fresh instance reprocessing the full
  staged-row backlog, so it uses a unique `triggeredAt` parameter instead. See
  docs/adr/0026.
- **Any Postman/test re-run against fixed settlement dates or job-parameter values
  will hit Spring Batch's own `JobInstanceAlreadyCompleteException` on the second
  run** — this is Spring Batch correctly refusing to redo already-completed work, not
  a bug, but it means every settlement test/demo request needs a genuinely unique
  date or run-suffix per execution against this persistent database. Hit and fixed in
  both the JUnit tests and the Postman collection (a prerequest script generates a
  fresh random date). See docs/adr/0026.
- **If `wsl --install` fails with a generic "Catastrophic failure"**: on this machine
  that meant the Microsoft Store / app-package pipeline `wsl --install` depends on was
  broken, not the underlying Windows features. Fix: enable the two required features
  directly via DISM (`dism.exe /online /enable-feature /featurename:Microsoft-Windows-Subsystem-Linux /all /norestart`
  and same for `VirtualMachinePlatform`), restart, then install the WSL app package
  manually from `https://github.com/microsoft/WSL/releases` (a `.msixbundle`, installed
  via `Add-AppxPackage`) instead of letting `wsl --install` fetch it through the Store.
  Docker Desktop doesn't need a specific Linux distro installed — it creates its own
  internal WSL distros once WSL2 itself works.
- **Running a service directly (`java -jar ...`) requires the Postgres env vars to
  already be in that process's environment** — `.env` isn't read automatically outside
  Docker Compose. Load it into your shell first: bash — `set -a && source .env && set
  +a`; PowerShell — there's no direct equivalent, set each `$env:VAR` individually or
  use a small script. This is new as of catalog-service (Phase 0's three services never
  needed a database).
- **`demo_orders`/`demo_order_items` in catalog_db and the `/api/demo/orders/**`
  endpoint are a throwaway harness for the Phase 1 N+1 exercise only** — not the real
  Order domain, which arrives in Phase 5 (order-service) with its own database. See the
  package-info in `catalog-service`'s `orderdemo` package.
- **inventory-service's decrement endpoint can return `429 Too Many Requests`** —
  that's the `SkuAdmissionGate` (a per-SKU `ReentrantLock`, not the DB) failing fast
  under heavy concurrent load on one SKU, not an error. See
  [docs/adr/0010-sku-admission-gate.md](docs/adr/0010-sku-admission-gate.md).
- **`InventoryItem`'s `@Version` column is entity-wide** — it can't be "on" for one
  code path and "off" for another on the same entity. The naive/synchronized decrement
  paths deliberately write via a bulk JPQL `UPDATE`
  (`InventoryItemRepository.bulkUpdateAvailableQuantity`) instead of `save()`,
  specifically to bypass this and stay genuinely naive — a real bug this project hit
  while building the exercise, not a hypothetical. See
  [docs/adr/0009-inventory-concurrency-control.md](docs/adr/0009-inventory-concurrency-control.md).
- **inventory-service tests run real concurrent threads against the real native
  Postgres `inventory_db`** — several are deliberately NOT `@Transactional` (wrapping
  a concurrency test in one transaction would serialize everything through a single
  connection and defeat the point); they clean up their own seeded rows in
  `@AfterEach` instead.
- **A bare `new InventoryService(repository)` cannot exercise `decrementPessimistic`
  at all** — `@Transactional` only takes effect through Spring's proxy around the
  *managed* bean; a manually-constructed instance has no transactional proxy, so its
  pessimistic-lock query throws `InvalidDataAccessApiUsageException: Query requires
  transaction be in progress`. Hit directly while writing
  `InventoryControllerConcurrencyTest` for
  [docs/engineering-practices/debugging-playbook.md](docs/engineering-practices/debugging-playbook.md)'s
  worked example — the fix was varying only `SkuAdmissionGate` instances across the
  same real managed `InventoryService` bean, not constructing a second raw service
  instance the way `InventorySynchronizedConcurrencyTest`'s (non-transactional)
  method under test can get away with.
- **`SkuAdmissionGate`'s per-SKU lock is JVM-local and will mask a wrong-method
  regression within a single instance** — a concurrency test hitting one instance of
  `InventoryController` can pass even if the controller is wired to the wrong
  `InventoryService` decrement method, since the gate itself fully serializes calls
  for a given SKU regardless of which inner method runs. Proving the regression
  needs a cross-instance test (two independent gates, docs/engineering-practices/debugging-playbook.md) —
  a real dead end hit and documented, not assumed away.
- **cart-service's `GET /api/carts/{cartId}` never 404s** — an unseen cart is just an
  empty cart. Nothing is written to Redis until the first mutation (`addItem`/
  `removeItem`); a pure read on a never-touched cart leaves no trace in Redis at all.
- **cart-service requires Redis running** (`docker compose up -d redis` from the repo
  root) before starting the service or running its tests — same category of
  requirement as catalog-service/inventory-service needing Postgres env vars, just a
  different piece of infra.
- **cart-service's concurrency correctness rests entirely on `ConcurrentHashMap.compute`**
  — no explicit lock anywhere in `CartService`. See
  [docs/adr/0011-cart-concurrent-map-choice.md](docs/adr/0011-cart-concurrent-map-choice.md)
  for the measured throughput difference (12.3x, against `Collections.synchronizedMap`)
  and concepts.md's "HashMap Internals" section for the bucket-locking mechanics it
  relies on.
- **pricing-service has no database and no Redis** — it's pure computation given the
  request's inputs (line items, one discount type, a list of add-ons), so it doesn't
  need `POSTGRES_ADMIN_PASSWORD` or any other infra env var to run or to test.
- **pricing-service's discount is resolved per-request, not via `@ConditionalOnProperty`**
  — unlike catalog-service's search-engine toggle (a deployment-time, fixed choice), a
  cart's active promotion genuinely varies request to request, so `DiscountStrategy` is
  instantiated directly in `PricingService` based on the request's `discountType`, the
  classic (request-time) application of Strategy rather than the conditional-bean
  (deployment-time) variant already used elsewhere in this project.
- **`discountValue` is required for `PERCENTAGE`/`FLAT_AMOUNT` and ignored for
  `NONE`/`BOGO`** — a 400 if it's missing for a type that needs it, validated in
  `PricingService` rather than via a bean-validation annotation, since it's a
  cross-field rule (whether the field is required depends on another field's value).
  See [docs/adr/0012-strategy-vs-decorator.md](docs/adr/0012-strategy-vs-decorator.md)
  for why discounts are Strategy (exactly one) while add-ons are Decorator (any
  combination) — including real code sketches of what breaks if you swap them.

---

## 4. Setup

### Prerequisites
- Java 21 (JDK) — `java -version` should report 21.x
- Maven 3.9+ — `mvn -version`
- PostgreSQL installed natively, with the ShopSphere role/databases created — follow
  [scripts.md](scripts.md) if you haven't already (§1 DDL, then §2 to verify)
- Docker Desktop (with WSL2) — needed for Redis (cart-service) and the 3-broker Kafka
  cluster (order-service). See §3 if `wsl --install` fails with "Catastrophic failure."

### One-time setup
1. Clone/open this repo.
2. Copy `.env.example` to `.env` and fill in real values (or keep the defaults if
   you're the only user of this local instance).
3. Run the DDL in [scripts.md §1](scripts.md#1-ddl--create-the-role-and-databases)
   against your native Postgres if you haven't already, then §2 to verify each database
   is reachable and writable.
4. Build everything once from the repo root:

   ```
   mvn clean package -DskipTests
   ```

   This should complete without errors and produce a runnable jar under
   `<module>/target/` for each of `config-server`, `discovery-server`, `api-gateway`,
   `catalog-service`, `inventory-service`, `cart-service`, `pricing-service`,
   `order-service`, `payment-service`, `shipping-service`, `notification-service`,
   `bulk-import-service`, `batch-service`.

   To run catalog-service's or inventory-service's tests (both hit the real native
   Postgres install, no mocks/Testcontainers — see `scripts.md`), the Postgres env
   vars must be in your shell first: `set -a && source .env && set +a && mvn -pl
   catalog-service,inventory-service test` (bash). Without `POSTGRES_ADMIN_PASSWORD`
   set, the tests fail fast with a clear placeholder-resolution error rather than
   silently using some default. inventory-service's concurrency tests take a few
   seconds each — they're firing real concurrent threads at real Postgres
   transactions, not mocking anything.

   cart-service's tests need the Redis container running instead:
   `docker compose up -d redis && mvn -pl cart-service test`.

   pricing-service needs neither — it's pure computation, `mvn -pl pricing-service
   test` works standalone with no other infra running.

   order-service's tests need both the Postgres env vars *and* the Kafka cluster up
   (its Saga tests hit real Postgres; its partitioning test produces/consumes against
   the real 3-broker cluster): `docker compose up -d kafka-1 kafka-2 kafka-3 && set -a
   && source .env && set +a && mvn -pl order-service test`.

   payment-service's tests need only the Postgres env vars — no Kafka, no Redis; its
   CircuitBreaker/Bulkhead tests are pure Resilience4j + Spring context, no other infra:
   `set -a && source .env && set +a && mvn -pl payment-service test`.

   shipping-service's tests need both the Postgres env vars *and* the Kafka cluster up
   (same reasoning as order-service — its listener tests produce/consume against the
   real cluster, including a real dead-letter-topic): `docker compose up -d kafka-1
   kafka-2 kafka-3 && set -a && source .env && set +a && mvn -pl shipping-service test`.

   notification-service's tests need Redis *and* the Kafka cluster up — no Postgres env
   vars needed at all (no relational DB): `docker compose up -d redis kafka-1 kafka-2
   kafka-3 && mvn -pl notification-service test`.

   bulk-import-service's tests need only the Postgres env vars — no Kafka, no Redis:
   `set -a && source .env && set +a && mvn -pl bulk-import-service test`. The
   OOM-reproduction test forks its own constrained-heap (`-Xmx128m`) JVM subprocesses
   and generates a real ~120MB CSV file in a temp directory — it takes a few seconds
   longer than the other tests in this module.

   batch-service's tests need the Postgres env vars *and* the Kafka cluster up (three
   real databases: `batch_db`, plus read-only connections to `order_db` and
   `bulk_import_db` — see docs/adr/0026): `docker compose up -d kafka-1 kafka-2
   kafka-3 && set -a && source .env && set +a && mvn -pl batch-service test`. The
   price-update throughput test inserts and processes 500,000 rows and takes
   noticeably longer (~1 minute) than the rest of this module's tests.

---

## 5. How to run it

Start in this order — each one depends on the previous being reachable (config-server
first since the others pull their config from it; discovery-server before api-gateway
since the gateway registers with it on startup):

```
# 1. Config server — from repo root
cd config-server
java -jar target/config-server-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8888/actuator/health` → `{"status":"UP"}`

```
# 2. Discovery server (Eureka) — new terminal, from repo root
cd discovery-server
java -jar target/discovery-server-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8761/actuator/health` → `{"status":"UP"}`, or open
http://localhost:8761 in a browser to see the Eureka dashboard.

```
# 3. API gateway — new terminal, from repo root
cd api-gateway
java -jar target/api-gateway-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8081/actuator/health` → `{"status":"UP"}`, and confirm
it registered with Eureka:

```
curl -H "Accept: application/json" http://localhost:8761/eureka/apps
```
should list an application named `API-GATEWAY`.

```
# 4. Catalog service — new terminal, from repo root. Needs the Postgres env vars in
# its own process environment (see §3) since it's not running under Docker Compose.
cd catalog-service
# bash:
set -a && source ../.env && set +a && java -jar target/catalog-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8082/actuator/health` → `{"status":"UP"}`. On first
start you should see Flyway run `V1__init_catalog_schema.sql` in the log — that's
`products`/`demo_orders`/`demo_order_items` being created in `catalog_db`.

```
# 5. Inventory service — new terminal, from repo root. Same env-var requirement as
# catalog-service (§3).
cd inventory-service
set -a && source ../.env && set +a && java -jar target/inventory-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8084/actuator/health` → `{"status":"UP"}`. Flyway runs
`V1__init_inventory_schema.sql` on first start, creating `inventory_items` in
`inventory_db`.

```
# 6. Redis, then cart-service — new terminal, from repo root
docker compose up -d redis
cd cart-service
set -a && source ../.env && set +a && java -jar target/cart-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8083/actuator/health` → `{"status":"UP"}`.

```
# 7. Pricing service — new terminal, from repo root. No env vars needed — no database,
# no Redis, pure computation.
cd pricing-service
java -jar target/pricing-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8085/actuator/health` → `{"status":"UP"}`.

```
# 8. Kafka (3-broker KRaft cluster), then order-service — new terminal, from repo root.
# Same Postgres env-var requirement as catalog-service/inventory-service (§3).
docker compose up -d kafka-1 kafka-2 kafka-3
cd order-service
set -a && source ../.env && set +a && java -jar target/order-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8086/actuator/health` → `{"status":"UP"}`. Flyway runs
`V1__init_order_schema.sql` on first start, creating `orders`/`order_items`/
`order_audit_log`/`outbox_event` in `order_db`. Give the brokers a few seconds to elect
KRaft controllers before starting order-service if this is a cold `docker compose up`.

```
# 9. Payment service — new terminal, from repo root. Same env-var requirement as
# catalog-service/inventory-service (§3). No Kafka/Redis needed.
cd payment-service
set -a && source ../.env && set +a && java -jar target/payment-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8087/actuator/health` → `{"status":"UP"}`. Flyway runs
`V1__init_payment_schema.sql` on first start, creating `payments` in `payment_db`.
Restart order-service afterward if it started before payment-service was up, so its
`PaymentClient` resolves `payment-service` through Eureka correctly on first call.

```
# 10. Shipping service — new terminal, from repo root. Same env-var requirement as
# catalog-service/inventory-service (§3). Needs the Kafka cluster (started in step 8).
cd shipping-service
set -a && source ../.env && set +a && java -jar target/shipping-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8088/actuator/health` → `{"status":"UP"}`. Flyway runs
`V1__init_shipping_schema.sql` on first start, creating `shipments`/
`shipment_outbox_event` in `shipping_db`.

```
# 11. Notification service — new terminal, from repo root. Needs Redis (started in
# step 6) and the Kafka cluster (started in step 8) — no Postgres env vars at all.
cd notification-service
java -jar target/notification-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8089/actuator/health` → `{"status":"UP"}`. No Flyway —
notification-service has no relational database. To run more than one instance in the
same consumer group (the live rebalance exercise, see docs/adr/0020), start additional
instances with `--server.port=<other-port>
--notification.kafka.listener.concurrency=<6 / instance-count>` — leaving concurrency
at its single-instance default of 6 starves every instance but the first.

```
# 12. Bulk import service — new terminal, from repo root. Same Postgres env-var
# requirement as catalog-service/inventory-service (§3). No Kafka/Redis needed.
cd bulk-import-service
set -a && source ../.env && set +a && java -jar target/bulk-import-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8090/actuator/health` → `{"status":"UP"}`. Flyway runs
`V1__init_bulk_import_schema.sql` on first start, creating `staged_product_row` in
`bulk_import_db`. Creates `./bulk-import-dropfolder/{incoming,processing,exports}`
under its own working directory on startup — drop a CSV into `incoming/` to see the
drop-folder watcher pick it up with no HTTP call at all.

```
# 13. Batch service — new terminal, from repo root. Same Postgres env-var
# requirement as catalog-service/inventory-service (§3), plus the Kafka cluster
# (started in step 8) for the end-of-day-event trigger.
cd batch-service
set -a && source ../.env && set +a && java -jar target/batch-service-0.1.0-SNAPSHOT.jar
```
Verify: `curl http://localhost:8091/actuator/health` → `{"status":"UP"}`. Flyway runs
`V1__init_batch_schema.sql` on first start, creating `settlement`/
`product_price_snapshot` in `batch_db`; Spring Batch's own metadata tables
(`BATCH_JOB_INSTANCE` etc.) are created separately via
`spring.batch.jdbc.initialize-schema`. No Job runs automatically on startup
(`spring.batch.job.enabled: false`) — trigger one via `POST
/api/batch/settlement/run?date=YYYY-MM-DD`, a real end-of-day Kafka message, or
(disabled by default) the nightly cron fallback.

To stop everything, `Ctrl+C` each terminal (or `pkill -f <jar-name>`). Redis and Kafka
are fine to leave running (`docker compose down` to stop them if you want to — note
Kafka has no persistent volumes, so `down` loses topic data, `stop`/`start` doesn't).

### Try the full request path

```
curl -X POST http://localhost:8082/api/products -H "Content-Type: application/json" -d '{
  "sku": "SKU-DEMO-1", "name": "Wireless Mouse", "description": "Ergonomic wireless mouse",
  "category": "electronics", "price": 19.99, "stockQuantity": 50
}'
curl "http://localhost:8082/api/products?category=electronics&inStock=true&size=10"
curl "http://localhost:8082/api/products/SKU-DEMO-1"
curl "http://localhost:8082/api/products?size=1"   # nextCursor + hasMore demonstrate keyset pagination
```

`demo_orders`/`demo_order_items` still have no create endpoint by design (see the
`orderdemo` package-info) — seed those two tables directly via SQL if you want to hit
`GET /api/demo/orders/{id}` manually; the Postman collection's "Demo Orders" folder has
the exact statements.

The N+1 reproduction itself isn't something to poke at manually — it's proven by
`OrderDemoNPlusOneTest`, which asserts the exact query count (7 naive vs 1 fixed) using
Hibernate's `Statistics` API. Run it with:
`set -a && source .env && set +a && mvn -pl catalog-service test`.

Inventory:
```
curl -X POST http://localhost:8084/api/inventory -H "Content-Type: application/json" -d '{"sku": "SKU-DEMO-1", "initialQuantity": 50}'
curl http://localhost:8084/api/inventory/SKU-DEMO-1
curl -X POST http://localhost:8084/api/inventory/SKU-DEMO-1/decrement -H "Content-Type: application/json" -d '{"quantity": 3}'
```

Like the N+1 exercise, inventory's actual concurrency-safety claims (naive overselling,
`synchronized`'s cross-instance failure, the pessimistic/optimistic locking
comparison, the dirty-read/non-repeatable-read isolation findings) aren't things to
poke at manually — they're proven with exact numbers by
`Inventory*ConcurrencyTest`/`InventoryIsolationLevelTest`. Run them with:
`set -a && source .env && set +a && mvn -pl inventory-service test`.

Cart:
```
curl http://localhost:8083/api/carts/cart-1   # never 404s — an unseen cart is just empty
curl -X POST http://localhost:8083/api/carts/cart-1/items -H "Content-Type: application/json" -d '{"productId": "SKU-DEMO-1", "quantity": 2}'
curl -X POST http://localhost:8083/api/carts/cart-1/items -H "Content-Type: application/json" -d '{"productId": "SKU-DEMO-1", "quantity": 3}'   # merges to 5, doesn't overwrite
curl -X DELETE http://localhost:8083/api/carts/cart-1/items/SKU-DEMO-1
curl -X DELETE http://localhost:8083/api/carts/cart-1   # 204, clears it
```

Same pattern again: the actual concurrency claim (50 concurrent same-cart additions
lose no updates, and `ConcurrentHashMap` beats a single-lock structure by ~12x under
independent-key load) is proven by `CartConcurrentAddTest` and
`ConcurrentHashMapVsSynchronizedThroughputTest`, not by curling it by hand. Run with:
`docker compose up -d redis && mvn -pl cart-service test`.

Pricing:
```
curl -X POST http://localhost:8085/api/pricing/quote -H "Content-Type: application/json" -d '{
  "lineItems": [{"productId": "SKU-DEMO-1", "unitPrice": 20.00, "quantity": 2}],
  "discountType": "PERCENTAGE", "discountValue": 10,
  "addOns": ["GIFT_WRAP", "INSURANCE"]
}'
```
Try swapping `discountType` for `FLAT_AMOUNT` (with a `discountValue`), `BOGO` (no
`discountValue` needed), or `NONE`, and varying `addOns` — any subset of `GIFT_WRAP`,
`EXTENDED_WARRANTY`, `INSURANCE` composes. Run the full test suite (discount strategies,
decorator stacking, the two broken-alternative claims in the ADR) with:
`mvn -pl pricing-service test` — no other services or infra required.

Order (the checkout Saga — needs a SKU already registered in inventory-service, e.g.
via the inventory `curl` above):
```
curl -X POST http://localhost:8086/api/orders/checkout -H "Content-Type: application/json" -d '{
  "customerId": "customer-1",
  "items": [{"sku": "SKU-DEMO-1", "unitPrice": 19.99, "quantity": 2}],
  "discountType": "NONE", "discountValue": null, "addOns": [], "expedited": true
}'
curl http://localhost:8086/api/orders/1   # substitute the orderId the checkout call returned
```
The checkout response is `PAYMENT_CHARGED`, not `COMPLETED` — as of Phase 7, shipment
creation is asynchronous (shipping-service's `@KafkaListener`, not a synchronous
call). Re-`curl` the order a second or two later and it should show `COMPLETED`, with
a real `Shipment` row created in `shipping_db` in between. To see the compensation
path instead, set the line item's total so `unitPrice x quantity` reaches
`100000.00` or higher — payment-service's `PaymentGatewayClient.DECLINE_SENTINEL` —
and the response is a 422 with the Saga's failure reason immediately (before shipment
is ever requested); re-checking the SKU's inventory afterward shows the reservation
was released. To see the *async* failure/refund path instead, use a `customerId`
containing `SIMULATE-SHIPPING-FAILURE` — the checkout still returns `PAYMENT_CHARGED`
synchronously, but the order settles into `CANCELLED` a moment later, with the
payment genuinely refunded (check `payment_db` — the row transitions to
`REFUNDED`) and the inventory released. Same pattern as every other service: the
Saga's actual correctness claims (reverse-order compensation, exactly-one-partition
delivery per customer, the bounded executor's `CallerRunsPolicy`, priority-queue
ordering, compensating on a payment-service infrastructure failure, and now
compensating — with a real refund — on an async shipment failure too) are proven
with real assertions, not by curling it — see `OrderSagaOrchestratorTest`,
`OrderShipmentEventListenerTest`, `OrderEventPartitioningTest`,
`CheckoutExecutorPolicyTest`, and `FulfillmentDispatchQueueTest`. Run them with:
`docker compose up -d kafka-1 kafka-2 kafka-3 && set -a && source .env && set +a &&
mvn -pl order-service test`.

Payment (the charge endpoint payment-service calls also expose directly):
```
curl -X POST http://localhost:8087/api/payments/charge -H "Content-Type: application/json" -d '{"orderId": 1, "amount": 42.50}'
```
Set `amount` to `666.66` — `PaymentGatewayClient.FORCED_FAILURE_SENTINEL` — to trigger
a simulated gateway outage (502), or `100000.00`/higher for a normal business decline
(200, `approved: false`). Repeat the `666.66` call 5 times in a row and the circuit
opens — every call after that fails immediately with 503 until
`wait-duration-in-open-state` (5s) elapses, at which point one trial call is let
through again. The exact tuned thresholds (sliding window, failure rate, bulkhead pool
sizes) are proven, not just configured, by `PaymentGatewayCircuitBreakerTest` and
`PaymentGatewayBulkheadIsolationTest` — see docs/adr/0018. Run them with:
`set -a && source .env && set +a && mvn -pl payment-service test`.

Shipping (there's no synchronous "create shipment" endpoint — shipments are only ever
created by `ShipmentRequestListener` reacting to a real Kafka message, see the Order
example above; this endpoint just reads/cancels one that already exists):
```
curl http://localhost:8088/api/shipments/1   # substitute a real shipment id
curl -X POST http://localhost:8088/api/shipments/1/cancel
```
The retry/dead-letter-topic/business-failure-event mechanics aren't something to poke
at via curl either — they're proven by `ShipmentRequestListenerTest` (a normal request
creates a shipment and emits a `CREATED` event; the `SIMULATE-SHIPPING-FAILURE`
sentinel exhausts retries, lands on `shipment-requests.DLT`, **and** emits a `FAILED`
event — proving the DLT publish alone isn't what drives order-service's compensation)
— see docs/adr/0019. Run it with: `docker compose up -d kafka-1 kafka-2 kafka-3 &&
set -a && source .env && set +a && mvn -pl shipping-service test`.

Notification (there's no synchronous "send notification" endpoint either —
notification-service reacts to real `order-events` messages by choreography, see the
Order checkout example above; these two endpoints are introspection and a standalone
demo):
```
curl http://localhost:8089/api/notifications/recent
curl -X POST http://localhost:8089/api/notifications/marketing-blast -H "Content-Type: application/json" -d '{"subscriberCount": 5000, "executor": "VIRTUAL"}'
curl -X POST http://localhost:8089/api/notifications/marketing-blast -H "Content-Type: application/json" -d '{"subscriberCount": 5000, "executor": "PLATFORM"}'
```
Compare the two blast calls' wall-clock time by hand if you like, but the real,
repeatable proof (~3x speedup for virtual threads on this I/O-bound fan-out, run 3
times to confirm) is `MarketingBlastBenchmarkTest` — see docs/adr/0022. The idempotent
consume-and-send path (redelivery doesn't double-send) and the real Kafka round trip
are proven by `NotificationServiceIdempotencyTest` and
`OrderEventNotificationListenerTest` — see docs/adr/0021. Run them with:
`docker compose up -d redis kafka-1 kafka-2 kafka-3 && mvn -pl notification-service
test`.

Bulk Import (upload always goes through the real, bounded-memory streaming path —
there's no endpoint for the deliberately-OOMing naive reader, see below):
```
curl -X POST http://localhost:8090/api/bulk-import/products -F "file=@postman/fixtures/bulk-import-sample.csv"
curl "http://localhost:8090/api/bulk-import/staged-products?limit=5"
curl "http://localhost:8090/api/bulk-import/order-history-export/benchmark?rowCount=20000"
```
Drop a CSV into `bulk-import-service/bulk-import-dropfolder/incoming/` (created on
first startup) instead of using `curl`, and watch it get moved to `processing/` and
imported with no HTTP call at all. The naive-vs-streaming OOM claim isn't something to
poke at via curl — `NaiveVsStreamingImportOomTest` forks two constrained-heap
(`-Xmx128m`) JVM subprocesses against the identical ~120MB/2M-row generated file: the
naive reader genuinely crashes with `OutOfMemoryError`, the streaming reader succeeds
— see docs/adr/0024. The memory-mapped-vs-sequential export claim (mmap wins by
~230-250x for genuine random access, only ~2.5-2.8x for purely sequential writes) is
proven with real measured numbers by `OrderHistoryExportBenchmarkTest` — see
docs/adr/0025. Run them with: `set -a && source .env && set +a && mvn -pl
bulk-import-service test`.

Batch (manual triggers — the real production triggers are a Kafka end-of-day event
and a disabled-by-default cron fallback, see below):
```
curl -X POST "http://localhost:8091/api/batch/settlement/run?date=2026-01-15"
curl -X POST "http://localhost:8091/api/batch/settlement/run-partitioned?date=2026-01-15"
curl "http://localhost:8091/api/batch/settlement/2026-01-15"
curl -X POST "http://localhost:8091/api/batch/price-update/run"
```
Substitute a date that actually has `orders` rows in `order_db` (from real checkouts,
Phase 5+) to see non-empty settlement output — an empty date still runs a real Job,
just with zero rows processed. Re-running the *same* date after it's already
completed returns 409 (`JobInstanceAlreadyCompleteException`) — Spring Batch
correctly refusing to redo already-completed work, not a bug; use a different date or
fix-and-retry a *failed* one to see the restart path. None of the real claims —
chunk-level restart after a poison row, partitioned-vs-single-threaded wall-clock
speedup (2062ms vs 594ms on 300 orders), 500,000-row price-update throughput
(~34s, ~14,500 rows/sec), or the real Kafka trigger — are provable via curl; they're
proven with real assertions by `SettlementJobRestartTest`,
`SettlementPartitioningBenchmarkTest`, `PriceUpdateJobThroughputTest`, and
`EndOfDayEventListenerTest` — see docs/adr/0026 and docs/adr/0027. Run them with:
`docker compose up -d kafka-1 kafka-2 kafka-3 && set -a && source .env && set +a &&
mvn -pl batch-service test`.

### API documentation (Swagger / OpenAPI)

catalog-service, inventory-service, cart-service, pricing-service, order-service,
payment-service, shipping-service, notification-service, bulk-import-service, and
batch-service each serve a generated OpenAPI 3 spec — nothing hand-maintained
separately; it's built from the `@Tag`/`@Operation`/`@Schema` annotations on the
controllers/DTOs, so it can't drift out of sync with the actual code the way a
hand-written spec can.

- Catalog Swagger UI: http://localhost:8082/swagger-ui/index.html (spec: `/v3/api-docs`)
- Inventory Swagger UI: http://localhost:8084/swagger-ui/index.html (spec: `/v3/api-docs`)
- Cart Swagger UI: http://localhost:8083/swagger-ui/index.html (spec: `/v3/api-docs`)
- Pricing Swagger UI: http://localhost:8085/swagger-ui/index.html (spec: `/v3/api-docs`)
- Order Swagger UI: http://localhost:8086/swagger-ui/index.html (spec: `/v3/api-docs`)
- Payment Swagger UI: http://localhost:8087/swagger-ui/index.html (spec: `/v3/api-docs`)
- Shipping Swagger UI: http://localhost:8088/swagger-ui/index.html (spec: `/v3/api-docs`)
- Notification Swagger UI: http://localhost:8089/swagger-ui/index.html (spec: `/v3/api-docs`)
- Bulk Import Swagger UI: http://localhost:8090/swagger-ui/index.html (spec: `/v3/api-docs`)
- Batch Swagger UI: http://localhost:8091/swagger-ui/index.html (spec: `/v3/api-docs`)

### Postman collection

[postman/ShopSphere.postman_collection.json](postman/ShopSphere.postman_collection.json)
(+ [postman/ShopSphere.postman_environment.json](postman/ShopSphere.postman_environment.json))
covers every HTTP scenario all ten domain services currently support — infra health
checks, product create (success/duplicate-409/validation-400), search with each
filter, keyset pagination across two pages (chained via a captured `nextCursor`),
get-by-sku (found/404), the demo-order endpoint (seeded/404), inventory
create/get/decrement (success/insufficient-stock-409/not-found-404/validation-400),
cart add/get/remove/clear (merge semantics, validation-400), pricing quotes across
every discount type plus stacked add-ons (validation-400), the checkout Saga (success
through to `PAYMENT_CHARGED` — shipment creation is async as of Phase 7, not proven
synchronously here — both compensation paths — payment decline and unknown SKU — each
verifying inventory was actually released back, plus validation-400), payment-service's
charge endpoint (success, business decline, simulated gateway-outage sentinel,
validation-400 — deliberately not the CircuitBreaker/Bulkhead thresholds themselves,
which live in payment-service's own tests instead, see below), shipping-service's
HTTP surface (not-found paths and gateway routing — shipment creation itself is
Kafka-driven, not a synchronous endpoint, so it's proven by
`ShipmentRequestListenerTest`/`OrderShipmentEventListenerTest` instead),
notification-service's HTTP surface (recent-sends introspection, the marketing-blast
demo for both executor types, validation-400 — the actual consume/idempotency/
rebalance mechanics are Kafka-driven and proven by
`NotificationServiceIdempotencyTest`/`OrderEventNotificationListenerTest` instead, see
below), bulk-import-service's HTTP surface (a real multipart CSV upload against a
committed fixture, staged-row introspection, the order-history export benchmark demo,
validation-400 for a missing file part — the naive-vs-streaming OOM proof and the
memory-mapped-vs-sequential benchmark numbers are proven by
`NaiveVsStreamingImportOomTest`/`OrderHistoryExportBenchmarkTest` instead, see below),
batch-service's HTTP surface (manual settlement/price-update Job triggers against a
date with no seeded data, so each call genuinely executes a real Spring Batch Job to
`COMPLETED` with zero rows — a real run, just an empty one; the actual chunk-restart,
partitioning-speedup, and throughput proofs need seeded cross-service Postgres data
Postman can't provide, so they're proven by
`SettlementJobRestartTest`/`SettlementPartitioningBenchmarkTest`/
`PriceUpdateJobThroughputTest`/`EndOfDayEventListenerTest` instead, see below), and
requests routed through the gateway's discovery-locator for all ten services.
Every request has real `pm.test` assertions, not just a saved call — import both
files into Postman, or run headlessly with
[Newman](https://github.com/postmanlabs/newman):

```
npx newman run postman/ShopSphere.postman_collection.json -e postman/ShopSphere.postman_environment.json --working-dir postman
```

`--working-dir postman` is required for the Bulk Import folder's file-upload request
to resolve its fixture (`postman/fixtures/bulk-import-sample.csv`) correctly — Newman
resolves a multipart `src` path relative to the working directory, not the collection
file's location.

Run folders top-to-bottom (or use the Collection Runner) — a few requests chain
variables from the one before (`testSku`, `productCursor`, `testInventorySku`,
`testCartId`, `testOrderSku1`/`testOrderSku2`, `checkoutOrderId`). All thirteen
services (plus Redis and the 3-broker Kafka cluster) must be running first (§5) —
give Eureka a moment after starting the last service before running the collection;
hitting it immediately after a service reports healthy can catch registration/
route-table propagation still in flight (harmless, just re-run). The Batch folder (5
requests, 9 assertions) uses a prerequest script generating a fresh random date each
run specifically so repeat Newman runs don't collide with Spring Batch's own
`JobInstanceAlreadyCompleteException` (see docs/adr/0026) — verified headlessly
twice in a row against a live gateway + batch-service, both passing cleanly. The Bulk
Import folder (5 requests, 8 assertions) has been run headlessly against a live
gateway + bulk-import-service twice in a row and passes cleanly both times (the
second run is what caught the memory-mapped-file Windows bug now fixed, see
docs/adr/0025); the Notification folder (5 requests, 9 assertions) was verified the
same way in Phase 8; the full collection was previously verified end-to-end at 68
requests/105 assertions before Phase 8 added the Notification folder.
(Every service's actual *concurrency*/*resilience*/*async* correctness isn't and can't
be meaningfully tested via Postman's single-threaded, stateless-between-runs requests —
that's what the respective `*ConcurrencyTest`/`*ThroughputTest`/
`OrderSagaOrchestratorTest`/`PaymentGatewayCircuitBreakerTest`/
`PaymentGatewayBulkheadIsolationTest`/`ShipmentRequestListenerTest`/
`OrderShipmentEventListenerTest`/`NotificationServiceIdempotencyTest`/
`OrderEventNotificationListenerTest`/`MarketingBlastBenchmarkTest`/
`NaiveVsStreamingImportOomTest`/`OrderHistoryExportBenchmarkTest`/
`SettlementJobRestartTest`/`SettlementPartitioningBenchmarkTest`/
`PriceUpdateJobThroughputTest`/`EndOfDayEventListenerTest`-family classes are for, see
above.)

---

## 6. Where to go next

- [ui-implementation-plan.md](ui-implementation-plan.md) — the Angular frontend's
  phase-by-phase build plan (§7 below covers current status)
- [UI_prompts.md](UI_prompts.md) — ready-to-paste prompts, one per frontend phase
- [implementation_plan.md](implementation_plan.md) — the full phase-by-phase build plan
  and concept-to-service traceability table
- [prompt.md](prompt.md) — ready-to-paste prompts, one per phase, to drive the next
  implementation step
- [concepts.md](concepts.md) — deep-dive explanations for the couple of concepts that
  are JDK internals rather than app-level features (HashMap internals, collision
  handling)
- [scripts.md](scripts.md) — native Postgres DDL/DML setup and verification scripts
- [postman/](postman/) — Postman collection + environment covering every current API scenario (§5 above)
- Swagger UI (catalog-service running) — http://localhost:8082/swagger-ui/index.html
- [docs/system-design.md](docs/system-design.md) — trade-off analysis (orchestration
  vs choreography, sync vs async, consistency vs availability) and scalability
  thinking (Phase 11)
- [docs/engineering-practices/debugging-playbook.md](docs/engineering-practices/debugging-playbook.md) —
  the six-step investigation playbook, exercised for real against a genuine
  reintroduced regression in inventory-service (Phase 11)
- [docs/runbooks/incident-kafka-consumer-lag.md](docs/runbooks/incident-kafka-consumer-lag.md) —
  a real, live-simulated poison-pill incident against notification-service's
  `order-events` consumer group, with a real fix verified live (Phase 11)
- `docs/adr/` — architecture decision records:
  [0001 (Maven build)](docs/adr/0001-maven-multi-module-build.md),
  [0002 (config-server native profile)](docs/adr/0002-config-server-native-profile.md),
  [0003 (native Postgres)](docs/adr/0003-postgres-native-install-for-local-dev.md),
  [0004 (Eureka self-preservation)](docs/adr/0004-eureka-single-node-self-preservation.md),
  [0005 (Flyway over ddl-auto)](docs/adr/0005-flyway-over-hibernate-ddl-auto.md),
  [0006 (keyset vs offset pagination)](docs/adr/0006-keyset-vs-offset-pagination.md),
  [0007 (N+1 fix)](docs/adr/0007-n-plus-one-fix.md),
  [0008 (missing config-client dependency)](docs/adr/0008-config-client-dependency-gap.md),
  [0009 (inventory concurrency control)](docs/adr/0009-inventory-concurrency-control.md),
  [0010 (SKU admission gate)](docs/adr/0010-sku-admission-gate.md),
  [0011 (cart ConcurrentHashMap choice)](docs/adr/0011-cart-concurrent-map-choice.md),
  [0012 (Strategy vs Decorator)](docs/adr/0012-strategy-vs-decorator.md),
  [0013 (Kafka replication/durability)](docs/adr/0013-kafka-replication-durability.md),
  [0014 (Saga orchestration)](docs/adr/0014-saga-orchestration.md),
  [0015 (transactional outbox + producer config)](docs/adr/0015-transactional-outbox-and-producer-config.md),
  [0016 (checkout executor policy)](docs/adr/0016-checkout-executor-policy.md),
  [0017 (fulfillment dispatch PriorityQueue)](docs/adr/0017-fulfillment-dispatch-priority-queue.md),
  [0018 (CircuitBreaker/Bulkhead tuning)](docs/adr/0018-circuit-breaker-bulkhead-tuning.md),
  [0019 (async shipment step + Kafka listener error handling)](docs/adr/0019-async-shipment-step-and-kafka-listener-error-handling.md),
  [0020 (consumer group + cooperative-sticky rebalancing)](docs/adr/0020-notification-consumer-group-and-cooperative-sticky-rebalancing.md),
  [0021 (manual ack + Redis-backed idempotency)](docs/adr/0021-manual-ack-and-redis-backed-notification-idempotency.md),
  [0022 (virtual threads vs platform thread pool)](docs/adr/0022-virtual-threads-vs-platform-thread-pool-for-marketing-blast.md),
  [0023 (choreography for notification-service)](docs/adr/0023-choreography-for-notification-service.md),
  [0024 (streaming vs in-memory bulk CSV ingestion)](docs/adr/0024-streaming-vs-in-memory-bulk-csv-ingestion.md),
  [0025 (memory-mapped vs sequential order-history export)](docs/adr/0025-memory-mapped-vs-sequential-order-history-export.md),
  [0026 (batch architecture, cross-service datasources, restart semantics)](docs/adr/0026-batch-architecture-cross-service-datasources-and-restart-semantics.md),
  [0027 (settlement partitioning + event-driven batch trigger)](docs/adr/0027-settlement-partitioning-and-event-driven-batch-trigger.md), and
  [0028 (frontend state management: Signals over NgRx)](docs/adr/0028-frontend-state-management.md)

---

## 7. Frontend (`shopsphere-ui`)

**Status: Phase F0 (Workspace, Shell & HTTP Foundation), Phase F1 (Catalog Browse &
Search), Phase F2 (Cart), Phase F3 (Pricing Quote Preview), Phase F4 (Checkout & Saga
Status Tracking), Phase F5 (Order History), Phase F6 (Admin: Inventory Management),
Phase F7 (Admin: Bulk Import & Batch Operations), and Phase F8 (Notifications
Observability) complete**, per [ui-implementation-plan.md](ui-implementation-plan.md),
and verified live against the real running backend (steps below). Angular 19,
standalone components throughout,
Angular Material (azure-blue prebuilt theme), Signals-based state (see
[docs/adr/0028](docs/adr/0028-frontend-state-management.md) for why, over NgRx). The
app shell (toolbar + side nav: Catalog/Cart/Orders/Admin), a shared HTTP interceptor
chain (base-URL prefixing + a business/infrastructure/unknown error taxonomy backed by
a `MatSnackBar`-based `NotificationService`), and a pseudo-`customerId` identity
(localStorage-persisted, since this backend has no real auth anywhere) are all wired
up (Phase F0). `/catalog` (faceted search — category, price range, in-stock —
debounced through RxJS `debounceTime`/`switchMap` so a fast second keystroke cancels
the previous in-flight request, plus catalog-service's real keyset "load more"
pagination) and `/catalog/:sku` (detail, loaded via a functional `ResolveFn`, now with
an Add-to-Cart control) are real screens, lazy-loaded (`loadComponent`), backed by a
Signals-based `ProductService` (Phase F1). **Note:** catalog-service has no free-text
search endpoint (only exact-match `category`, `minPrice`/`maxPrice`, `inStock`) — the
category field is a filter, not a substring search across name/description; see
`ProductSpecifications` in catalog-service. `/cart` is now a real screen too: a
Signals-based `CartService` (optimistic add/remove/clear/decrement with rollback on
failure — see [docs/adr/0029](docs/adr/0029-cart-optimistic-updates.md)) drives both
the cart table (enriched with product names/prices via `ProductService.getBySku`) and
the toolbar's `matBadge` item-count badge — one source of truth, no duplicated state
(Phase F2). The cart page now also shows a live pricing quote (`PricingQuoteComponent`)
— discount type/value + add-on checkboxes, debounced through RxJS `combineLatest` +
`debounceTime`, calling `POST /api/pricing/quote` with real per-item prices sourced via
a new shared `EnrichedCartService` (Phase F3). `/checkout` (`CheckoutComponent`) and
`/orders/:id` (`OrderStatusComponent`) are real now too — checkout embeds the *same*
`PricingQuoteComponent` from F3 (read via `@ViewChild`, not duplicated) plus an
expedited toggle, calls `POST /api/orders/checkout`, and renders a business-category
decline (400/422) inline immediately; the order-confirmation page polls
`GET /api/orders/{id}` every 1500ms (`interval` + `switchMap` + `takeWhile`) until the
Saga reaches `COMPLETED` or `CANCELLED`, guarded by `orderConfirmationGuard` so a
direct URL/refresh can't land there without having just checked out (Phase F4 —
see [docs/adr/0030](docs/adr/0030-saga-status-polling-ui.md)). **Two real corrections
found by testing against the live backend:** order-service's decline reason lives
under the JSON key `"error"` (not `"message"`/`"reason"`), and `PricingRejectedException`
(400) is exactly as business-decline-shaped as a 422 — both fixed in
`core/http/api-error.ts`'s shared error taxonomy. `/orders` (`OrderHistoryComponent`)
is a real screen now too: since order-service has no "list orders for a customer"
endpoint, every successful checkout's id is remembered in a localStorage-backed
`OrderHistoryService` (keyed by the pseudo-`customerId`) instead — the page states
this scoping plainly as visible content, not just a code comment. Each row
(`OrderHistoryRowComponent`) is individually `@defer (on viewport)`-ed, so a long
history doesn't fire a burst of simultaneous `GET /api/orders/{id}` calls on load —
only rows actually scrolled into view fetch. `orderConfirmationGuard` (F4) now also
allows direct navigation to `/orders/:id` when the id is already in that known-orders
list, not only right after a fresh checkout (Phase F5). `/admin/inventory`
(`AdminInventoryComponent`) is real now too — search/create/decrement/release against
inventory-service, gated behind a toolbar "Admin mode" toggle
(`AdminModeService`/`adminModeGuard`) that is explicitly **not** security (this
backend has no authentication anywhere — see
[docs/adr/0031](docs/adr/0031-admin-area-route-gating.md)). Decrement's `429`
(`SkuAdmissionGate` admission-gate rejection) gets its own inline "high contention,
try again" message with a retry button, distinct from the generic infrastructure
toast (Phase F6). `/admin/bulk-import` (`BulkImportAdminComponent`) and `/admin/batch`
(`AdminBatchComponent`) are real now too: a real CSV upload with genuine
`HttpEventType.UploadProgress`-driven progress against bulk-import-service, and all
three batch-service Job triggers plus the settlement results table — a client-side
`generateFreshSettlementDate()` helper avoids the documented
`JobInstanceAlreadyCompleteException` wall by default, and the `409` case (when it
does happen) is explained inline with a "generate a fresh date" control rather than
shown as a generic failure (Phase F7). **A related taxonomy correction:** `409` is
now categorized `business` (not `unknown`) in the shared error taxonomy — it's used
uniformly across this backend for "already exists"/"conflict, expected" outcomes
(catalog/inventory's create endpoints, inventory's insufficient-stock case, and now
batch's `JobInstanceAlreadyCompleteException`), never a genuine infrastructure
failure. `/admin/notifications` (`AdminNotificationsComponent`) is real now too: a
read-only feed polling `GET /api/notifications/recent` every 3s, plus a "Trigger
marketing blast" form (`POST /api/notifications/marketing-blast`) showing real
measured elapsed times for both executors. Deliberately **no** "send order
confirmation" control exists here — that path is only ever triggered by
order-service's Kafka event, by design (backend
`docs/adr/0023-choreography-for-notification-service.md`); this screen only ever
*observes* choreography, proven live by placing a real checkout and watching its
confirmation notification appear in the feed without this screen having called
anything to cause it (Phase F8).

**Run it:**
```
cd shopsphere-ui
npm install   # first time only
npm start     # ng serve — dev server on :4200, proxying /*-service/** to api-gateway :8081
```
Requires config-server, discovery-server, and api-gateway (§5 steps 1-3) running
first — `proxy.conf.json` forwards every backend-service path prefix
(`/catalog-service`, `/cart-service`, etc.) to `http://localhost:8081` server-side, so
the browser never needs api-gateway to emit CORS headers in local dev. The cart page
additionally needs cart-service and Redis up (§5 step 6:
`docker compose up -d redis` then start cart-service) and, for the pricing quote,
pricing-service up (§5 step 7 — no infra dependency of its own). Checkout needs the
full Saga stack: inventory-service, payment-service, shipping-service, and the
3-broker Kafka cluster (§5 steps 5, 8-10) in addition to order-service itself. Verified
live: with the entire stack up, `curl` through the dev-server proxy at the exact paths
the app uses confirms catalog search, sku lookup, cart-service's add/merge/remove/clear
semantics, pricing-service's quote calculation (matching README's own documented
example numbers exactly), and — the real centerpiece — all three checkout Saga
outcomes: a happy-path order settling to `COMPLETED`, the `100000.00` sentinel
producing a real `422` with the actual Saga failure reason, and a
`SIMULATE-SHIPPING-FAILURE` customerId settling to `CANCELLED` with a refund; and
(Phase F5) both of those same order ids still resolving correctly via
`GET /api/orders/{id}` afterward — the exact call each `/orders` row makes; and
(Phase F6) inventory-service's create/look-up/decrement/release/404 all confirmed
against real HTTP responses; and (Phase F7) a real 2-row CSV uploaded and imported
into bulk-import-service, all four batch-service endpoints exercised for real
(`run`/`run-partitioned`/`price-update/run` each returning a real `COMPLETED`
`JobRunSummary`), and — deliberately re-running settlement for the same date — a
genuine `409` confirming the exact status code the UI's conflict handling checks for;
and (Phase F8) the choreography proof itself — a fresh checkout (order 1382) placed
with notification-service never told about it directly, its confirmation
notification appearing in `GET /api/notifications/recent` a few seconds later purely
because order-service published to Kafka, plus both marketing-blast executors
triggered for real with genuinely different measured elapsed times (110ms virtual vs
464ms platform for 1000 subscribers, consistent with the documented speedup
direction). **One honest limitation:** a real `429` from `SkuAdmissionGate` could not
be reliably reproduced via shell-spawned `curl` concurrency in this environment (each
`curl` call is a fresh OS process, staggering actual arrival at the server) — the
mechanism itself is already proven real at the backend level, and the frontend's
specific handling of it is instead proven deterministically by a unit test (below).
The proxy genuinely round-trips through the gateway's discovery-locator routing to
live services, not a mock.

**Unit tests:** `cd shopsphere-ui && npx ng test --watch=false --browsers=ChromeHeadless`
(needs a local Chrome install — Karma's default launcher needs a real browser binary).
These exist specifically to prove behaviors no headless-browser tool in this
environment could otherwise confirm, each verified to actually fail (not just pass by
construction) when the behavior under test was temporarily broken:
`product.service.spec.ts` proves a fast second filter change genuinely cancels the
previous in-flight request (`switchMap`) rather than racing it; `cart.service.spec.ts`
proves `CartService` rolls back to the exact prior snapshot — not just "undo the local
edit" — when a mutation's HTTP call fails, including the two-call compound
`decrementItem` operation (see `docs/adr/0029`); `pricing-quote-form.validators.spec.ts`
table-tests the discount-value-required rule against every `DiscountType`;
`pricing-quote.component.spec.ts` proves the debounced live-quote pipeline only fires
when the cart is non-empty, all prices are resolved, and the form is valid, and that it
cancels a stale in-flight quote request the same way `switchMap` does in F1 — this is
also where a real, non-obvious Angular testing gotcha was found and documented: a
component-level `effect()` needs that component's own `fixture.detectChanges()`, not
`TestBed.flushEffects()` alone, to actually run. `order-status.component.spec.ts`
proves the F4 centerpiece claim — that `/orders/:id`'s polling loop genuinely stops
once the order reaches `COMPLETED`/`CANCELLED`, asserting zero further HTTP requests
no matter how much additional virtual time elapses — verified to actually fail (with
the exact expected message) when `takeWhile` was temporarily removed;
`order-confirmation.guard.spec.ts` proves direct navigation without `fromCheckout`
router state is blocked and redirected to `/cart`, while navigation carrying that
state — or an id already in the Phase F5 known-orders list — is allowed through (this
third branch verified to genuinely matter by temporarily short-circuiting it to
`false` and watching that specific test fail); `order-history.service.spec.ts`
(Phase F5) proves the localStorage round-trip survives a simulated page reload (a
fresh service instance reading the same persisted list) and that re-adding an id
moves it to the front rather than duplicating it. `admin-mode.guard.spec.ts` (Phase
F6) proves the admin-area guard's block/allow branches; `admin-inventory.component.spec.ts`
proves the 429-on-decrement case sets a specific, retry-able message that a different
failure (e.g. insufficient stock, 409) does not — confirmed to genuinely depend on the
exact status-code check by temporarily pointing it at an unreachable value and
watching the test fail before restoring it. `bulk-import-admin.component.spec.ts`
(Phase F7) proves upload progress tracks real `HttpEventType.UploadProgress` events
(two distinct events, 25% then 75%) rather than a fake animation, and that
`reportProgress: true` is genuinely set on the request; `admin-batch.component.spec.ts`
proves a `409` on a settlement trigger renders the specific "already ran... try a
different date" message, and `fresh-settlement-date.spec.ts` proves the date-uniquing
helper produces a valid past date that's genuinely randomized across calls — all three
confirmed to actually depend on the behavior under test by temporarily breaking it and
watching the corresponding test fail before restoring it, the same rigor applied
throughout this plan. `admin-notifications.component.spec.ts` (Phase F8) proves the
recent-notifications poll genuinely stops once the component is destroyed (this feed
has no terminal state, unlike F4's — `toSignal`'s automatic `DestroyRef` cleanup is
what stops it), confirmed by temporarily passing `manualCleanup: true` and watching
it fail before restoring it; every test's `httpMock.verify()` also stands as the
"never calls anything Kafka-should-trigger" proof this phase's senior-assessment bar
asks for — any unexpected request would fail it.
