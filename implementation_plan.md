# ShopSphere — Learning-by-Building E-Commerce Platform

**Goal:** implement each concept from the assessment sheet as one concrete, reviewable feature in a real Spring Boot / microservices e-commerce system — one concept at a time, phase by phase — rather than as isolated toy snippets. Every phase ends with a "senior engineer assessment" checklist: the bar a staff/principal reviewer would hold the PR to, not just "does it compile."

Concepts that are JDK/broker *internals* rather than app-level implementation choices are deliberately **not** built by hand — they're explained in [concepts.md](concepts.md) and referenced from the phase where the built-in type is actually used.

---

## 0. Ground rules

- **One concept, one PR.** Each row in the traceability table (§5) should be able to point at a single commit/PR.
- **ADR discipline.** Every non-trivial design decision (Strategy vs Decorator, orchestration vs choreography, sync vs async checkout, isolation level choice, etc.) gets a short ADR in `docs/adr/NNNN-title.md` (context → decision → consequences → alternatives rejected). This is where "Technical Communication" and "Design Decisions" get exercised for real. **Numbers are assigned sequentially at the time an ADR is actually written** — the `NNNN-title.md` names mentioned throughout this plan and in `prompt.md` are illustrative filenames, not reserved numbers; always use the next free number in `docs/adr/` when you write one.
- **Seed real failure modes, don't just narrate them.** N+1 queries, dirty reads, rebalancing, rejected-task storms, and a production incident are *reproduced* under load/tests, not just described.
- **Local-but-real infra.** Kafka (3-broker) and Redis run via Docker Compose once Docker Desktop is available. PostgreSQL runs on the developer's **native** local install instead of in Docker (see `scripts.md`) — that decision predates Docker Desktop being installed on this machine and is documented in `docs/adr/0003-postgres-native-install-for-local-dev.md`.

---

## 1. Tech stack

| Layer | Choice |
|---|---|
| Language / runtime | Java 21 (LTS — needed for virtual threads) |
| Framework | Spring Boot 3.2.5, Spring Cloud 2023.0.x |
| Messaging | Apache Kafka (3-broker cluster via Docker Compose) |
| Persistence | PostgreSQL, **one database per service** (true microservice isolation — see below), Spring Data JPA / Hibernate |
| Cache / shared state | Redis (cart, rate limiting) |
| Batch | Spring Batch 5.x |
| Resilience | Resilience4j |
| Build | Maven multi-module (single parent `pom.xml`; see [Phase 0 ADR 0001](docs/adr/0001-maven-multi-module-build.md)) |
| Observability | Micrometer + Prometheus + Grafana, structured logging |

**Local dev credentials & DB topology:** PostgreSQL runs on the developer's **native local install** (port `5432`), not in Docker — see `scripts.md` for the setup/verification scripts and `docs/adr/0003-postgres-native-install-for-local-dev.md` for why. It holds one database per service (`catalog_db`, `pricing_db`, `inventory_db`, `order_db`, `payment_db`, `shipping_db`, `bulk_import_db`, `batch_db`) under one shared admin login (`shopsphere_admin`). `cart-service` and `notification-service` use Redis only — neither needs a database. Credentials live in a git-ignored `.env` at the repo root (copy `.env.example` to `.env` and fill in real values — never commit `.env`); nothing in this plan, any ADR, or any `application.yml` should ever contain a literal password.

`docker-compose.yml` now runs Redis (added Phase 2, for cart-service) and a 3-broker Kafka KRaft cluster (added Phase 5, for order-service's transactional outbox — `apache/kafka:3.7.0`, no ZooKeeper, no persistent volumes). `db/init/01-create-databases.sql` is a dormant leftover from an earlier Dockerized-Postgres approach that was superseded by the native install before any real work depended on it — harmless to keep in case Docker Postgres is ever reintroduced, but not part of the current setup path (see README.md for the current setup path).

### Local port assignments

Reserved up front so later phases don't collide with each other or with other local processes — port `8080` was already taken by something else on this machine, which is why the gateway moved to `8081`.

| Service | Port | Notes |
|---|---|---|
| config-server | 8888 | Spring Cloud Config convention |
| discovery-server | 8761 | Eureka convention |
| api-gateway | 8081 | moved off 8080 — already in use locally |
| catalog-service | 8082 | Phase 1 |
| cart-service | 8083 | Phase 2 |
| inventory-service | 8084 | Phase 3 |
| pricing-service | 8085 | Phase 4 |
| order-service | 8086 | Phase 5 |
| payment-service | 8087 | Phase 6 |
| shipping-service | 8088 | Phase 7 |
| notification-service | 8089 | Phase 8 |
| bulk-import-service | 8090 | Phase 9 |
| batch-service | 8091 | Phase 10 |
| Postgres (native) | 5432 | scripts.md |
| Redis | 6379 | via `docker-compose.yml`, Phase 2 |
| Kafka brokers | 29092/29093/29094 (host-facing `EXTERNAL` listener; 9092 internal to the Docker network) | via `docker-compose.yml`, Phase 5 |

---

## 2. Service map

```
                          ┌───────────────────┐
                          │  Config Server      │◄── all services on startup
                          └───────────────────┘
                          ┌───────────────────┐
                          │  Eureka Discovery   │
                          └───────────────────┘
                                   ▲
                          ┌───────────────────┐
              client ───► │  API Gateway        │
                          └───────────────────┘
                     ┌────────────┼────────────┬───────────────┐
                     ▼            ▼            ▼               ▼
             catalog-service  cart-service  pricing-service  inventory-service
                     │            │            │               │
                     └─────┬──────┴─────┬──────┴───────┬───────┘
                           ▼             ▼              ▼
                     order-service ──► payment-service ──► shipping-service
                           │  (Saga orchestrator, outbox)
                           ▼
                     Kafka: order-events / payment-events / shipping-events
                           │
                     ┌─────┴──────┐
                     ▼            ▼
           notification-service  batch-service (Spring Batch, event-triggered)
                                       ▲
                                 bulk-import-service (large file ingestion)
```

Each box is its own deployable Spring Boot app, own Postgres schema, communicating synchronously via REST/OpenFeign for queries and asynchronously via Kafka for state-change events.

---

## 3. Phased roadmap

### Phase 0 — Foundation
**Status: complete.** `config-server`, `discovery-server`, and `api-gateway` are built (Maven multi-module, Java 21, Spring Boot 3.2.5) and were verified running end-to-end — config-server serving shared config, discovery-server showing a healthy registry, api-gateway registering itself as `API-GATEWAY` in Eureka. PostgreSQL is wired via the native local install (see `scripts.md`), not Docker. The one piece left after Phases 1-4, the Kafka 3-broker cluster, was built as part of Phase 5 once order-service actually needed it — see below.

**Build:** Maven multi-module repo skeleton, `config-server`, `discovery-server` (Eureka), `api-gateway`. Docker Compose runs Redis (Phase 2) and a 3-broker Kafka KRaft cluster (Phase 5).
**Concepts landed:**
- *Spring Cloud → Config Server*: done — all services pull shared config from it (native file-backed profile locally, see `docs/adr/0002-config-server-native-profile.md`); per-service/per-profile override files (`<service>.yml`, `<service>-<profile>.yml`) get added to `config-server/config-repo/` starting Phase 1, as each service needs one.
- *Producer Architecture → Replication, Leader/Follower*: **landed in Phase 5.** 3-broker KRaft cluster (`apache/kafka:3.7.0`), `order-events` topic with `replication.factor=3`, `min.insync.replicas=2`. Exercised live: 60 messages produced with the current partition leader broker killed mid-stream — zero producer errors, leader failed over, 60/60 messages present on re-consume. See `docs/adr/0013-kafka-replication-durability.md`.
**Senior assessment:** does config change require a redeploy? (No — verified.) Does killing one broker keep the cluster serving, and is `min.insync.replicas` justified in an ADR against latency cost? (Yes — verified live, see ADR 0013.)

### Phase 1 — Catalog Service (`catalog-service`)
**Status: complete.** Built, tested (9/9 tests passing, including the N+1 query-count
proof), and verified running live end-to-end alongside config-server/discovery-server —
search/filter/pagination, get-by-sku, and the demo-order endpoint all exercised over
real HTTP against real Postgres.

**Concepts:** JPA/Hibernate (*Custom Queries*, *N+1 Problem*, *Fetch Strategies*), Database Design (*Pagination*), Spring Core (*Conditional Beans*, *Profiles & Configuration*).
**Concrete work:**
- `ProductRepository` with a `@Query`/JPA Specification for faceted search (category + price range + in-stock).
- Deliberately reproduce N+1 on `GET /orders/{id}` → `order.items[].product` (log SQL count with Hibernate statistics), then fix with `@EntityGraph`/fetch-join and prove the query count drop in a test.
- `@ConditionalOnProperty("catalog.search.engine", havingValue="elastic")` toggling between a JPA-backed search bean and a stub search bean — shows conditional bean wiring, not just `@Profile`.
- Keyset (seek) pagination for the product listing endpoint instead of `OFFSET` past the first few thousand rows; ADR comparing offset vs keyset pagination cost at scale.

**What actually shipped, concretely:** `Product` entity + Flyway-owned schema (`docs/adr/0005`); `ProductRepository` combines a real `@Query` (`findBySkuIgnoreCase`) with a hand-rolled `CriteriaBuilder` keyset query (`ProductRepositoryImpl`) that reuses the same `Specification` filter predicates the JPA search path uses — avoids the COUNT query a `Page<T>` return type would force (`docs/adr/0006`); the N+1 exercise uses a throwaway `demo_orders`/`demo_order_items` harness (not the real Order domain) with both the naive and `@EntityGraph`-fixed load paths, proven via Hibernate `Statistics` in `OrderDemoNPlusOneTest` (7 queries naive, 1 fixed — exact numbers, not just "fewer"; `docs/adr/0007`); `ProductSearchService` has two `@ConditionalOnProperty`-gated implementations (`JpaProductSearchService`, `StubElasticProductSearchService`) verified in isolation with `ApplicationContextRunner`, no database needed for that test.

**Real gap found and fixed along the way:** none of the Phase 0 services actually had `spring-cloud-starter-config` on the classpath, so `spring.config.import: optional:configserver:...` had been silently doing nothing since Phase 0 — invisible until catalog-service needed a real config-server-supplied value (its datasource URL) with no working default. Fixed by adding the dependency to `discovery-server`, `api-gateway`, and `catalog-service` (`docs/adr/0008`). **Every service module from Phase 2 onward must include this dependency from the start.**

**Follow-up hardening (post-Phase-1-completion):** detailed Javadoc added across every public class/method in catalog-service; springdoc-openapi wired in (`OpenApiConfig` + `@Tag`/`@Operation`/`@Schema` annotations on controllers and DTOs) — Swagger UI at `/swagger-ui/index.html`, spec at `/v3/api-docs`; a `POST /api/products` create endpoint was added (blank-SKU pre-check plus a `DataIntegrityViolationException` catch as the actual race-safe guarantee, returning 409 either way) specifically so the API had a way to seed its own data — a GET-only API can't be meaningfully "tested end-to-end," it can only be inspected against whatever happens to already be in the database. A Postman collection + environment (`postman/`) covers every scenario with real `pm.test` assertions (not just saved requests) and was run against the live stack with Newman — 18 requests, 31 assertions, 0 failures.

### Phase 2 — Cart Service (`cart-service`)
**Status: complete.** Built after Docker Desktop (and WSL2, installed manually after
the Store-based path failed) was confirmed working. 7/7 tests passing, verified
running live end-to-end — registered with Eureka, add/get/remove/clear all exercised
over real HTTP against the real Redis container, plus gateway discovery-locator
routing confirmed.

**Concepts:** Collections (*ConcurrentHashMap*), Data Structures (*Choosing the Right DS*), Concurrency Design (*Concurrent Programming*).
**Concrete work:**
- Server-side cart backed by Redis, with a local `ConcurrentHashMap<CartId, Cart>` write-through cache; concurrent add-to-cart requests merged via `computeIfAbsent`/`compute` (no external lock needed).
- ADR: why `ConcurrentHashMap` over `synchronized HashMap` over `Collections.synchronizedMap` here — throughput under read-heavy/write-light access pattern.
- See [concepts.md](concepts.md) for the internals (bucket layout, hashing, collision handling) this design leans on.

**What actually shipped, concretely:** `CartService` mutates its local `ConcurrentHashMap<String, Cart>` exclusively through `compute`/`computeIfAbsent` — never a lock, never `synchronized`, never `Collections.synchronizedMap`. `CartConcurrentAddTest` proves correctness: 50 concurrent `+1` additions to the same cart/product land as exactly 50, no lost updates. `ConcurrentHashMapVsSynchronizedThroughputTest` isolates the lock-granularity variable from Redis I/O entirely (a fixed artificial delay stands in for "work," no network involved) and measures the throughput claim directly: **72ms vs 884ms — a measured 12.3x difference**, against a ~16x theoretical ceiling for 16 independent keys. `CartRedisWriteThroughTest` proves the write-through is real (not just an in-memory illusion) the same way inventory-service proved its concurrency bug — by constructing a second, independently-created `CartService` with its own empty cache and showing it can still read what the first instance wrote. Full reasoning in `docs/adr/0011`.

**Also extended per the now-standing convention:** detailed Javadoc, springdoc-openapi (Swagger UI + spec), and a new Postman folder (add/get/remove/clear, merge semantics, validation) — the full collection across all three domain services now runs 38 requests / 63 assertions against the live 6-service-plus-Redis stack with Newman, 0 failures.

### Phase 3 — Inventory Service (`inventory-service`)
**Status: complete.** Built out of the plan's default order (ahead of Phase 2 — see
above), since inventory-service only needs Postgres. 18/18 tests passing, including
exact-number proofs of every concurrency claim below, and verified running live —
registered with Eureka, create/get/decrement all exercised over real HTTP against real
Postgres, plus gateway discovery-locator routing confirmed.

**Concepts:** Thread Safety (*Synchronization*, *ReentrantLock*), Concurrency Design (*Shared Resources*), Transactions (*Isolation Levels*, *Dirty Reads*).
**Concrete work:**
- Stock decrement path: first implemented naively (read-then-write, no locking) → load test with concurrent orders on one SKU → demonstrate overselling.
- Fix #1: `synchronized` block around the in-process stock cache mutation — show it only fixes single-instance races, not cross-instance.
- Fix #2: DB-level fix — pessimistic `SELECT ... FOR UPDATE` vs optimistic `@Version` column; isolation level bumped to `READ_COMMITTED` (Postgres default) explicitly justified vs `SERIALIZABLE`, with a test that reproduces a dirty read under `READ_UNCOMMITTED`-style access (or documents why Postgres can't even demonstrate true dirty reads — most DBs don't support it — and shows the equivalent non-repeatable-read instead).
- `ReentrantLock` with `tryLock(timeout)` for a local reservation-hold cache (short-lived "soft hold" during checkout) where you need timed/interruptible acquisition that `synchronized` can't give you.
**Senior assessment:** can you articulate *why* the DB-level fix is the real fix and the in-process lock was a red herring for a multi-instance service?

**What actually shipped, concretely:** `InventoryService` keeps all four strategies side by side on purpose — `decrementNaive` and `decrementSynchronizedInProcess` exist only so their tests can falsify them, `decrementPessimistic` (`SELECT ... FOR UPDATE` via `@Lock(PESSIMISTIC_WRITE)`) is the only one `InventoryController` calls. `InventorySynchronizedConcurrencyTest` proves the "red herring" concretely: exactly 5/10 concurrent requests succeed when routed through one `InventoryService` instance, but more than 5 succeed the moment a second, independently-constructed instance (standing in for a second deployed replica) is introduced — same code, same lock type, different outcome. `InventoryIsolationLevelTest` uses raw JDBC (bypassing JPA) to prove Postgres cannot produce a true dirty read at any isolation level (it silently maps `READ_UNCOMMITTED` to `READ_COMMITTED`), then proves the anomaly `READ_COMMITTED` *does* allow — a non-repeatable read — and that `REPEATABLE_READ` prevents that same anomaly. `SkuAdmissionGate` (`docs/adr/0010`) layers a `ReentrantLock`-based fail-fast admission gate in front of the pessimistic fix, specifically not the correctness mechanism itself — a genuine architectural distinction (load-shedding vs. correctness) worth being able to articulate on its own.

**Real bug found and fixed along the way:** `@Version` is entity-wide in JPA, not scoped per code path — the first pass had every write (including the "naive" one) going through `repository.save(item)`, which made the naive/synchronized paths accidentally conflict-safe via Hibernate's automatic version check and defeated the entire exercise. Fixed by having those two paths write through a bulk JPQL `UPDATE` (`InventoryItemRepository.bulkUpdateAvailableQuantity`) that bypasses the persistence context entirely — itself a realistic stand-in for the kind of raw update naive code could issue without ever knowing a version column existed. Full writeup in `docs/adr/0009`.

**Also extended per the now-standing convention:** detailed Javadoc, springdoc-openapi (Swagger UI + spec), and a new Postman folder (create/get/decrement across all its success and failure scenarios, plus a gateway-routed check) — run against the live 5-service stack with Newman: 29 requests, 47 assertions, 0 failures.

### Phase 4 — Pricing Service (`pricing-service`)
**Status: complete.** 22/22 tests passing, verified running live end-to-end — every
discount type, stacked add-ons, and both validation failures exercised over real HTTP.
Pure computation, no persistence (Postgres or Redis) at all — the only phase so far
with no infra dependency, so its tests run standalone with no other services up.

**Concepts:** Behavioral Patterns (*Strategy*), Structural Patterns (*Decorator*), Design Decisions (*Strategy vs Decorator*).
**Concrete work:**
- `DiscountStrategy` interface with `PercentageDiscountStrategy`, `FlatAmountDiscountStrategy`, `BogoDiscountStrategy` — one algorithm selected per cart at checkout time.
- `PriceComponent` decorator chain for line-item add-ons — `GiftWrapDecorator`, `ExtendedWarrantyDecorator`, `InsuranceDecorator` — each wraps and adds to the base price independently and stackably.
- ADR: *Strategy vs Decorator* — Strategy picks **one** interchangeable algorithm (discount rule), Decorator **stacks** independent add-on behaviors (0..N wrappers) around a stable interface; show what breaks if you modeled add-ons as a Strategy (can't combine two at once) or discounts as Decorators (order-dependent stacking of mutually exclusive rules gets weird fast).

**What actually shipped, concretely:** `PricingService.quote` resolves exactly one `DiscountStrategy` from the request's `discountType` (a request-time Strategy selection — different in kind from catalog-service's deployment-time `@ConditionalOnProperty` toggle, worth contrasting) and folds any selected add-ons into a `PriceComponent` decorator chain around the discounted subtotal. `DiscountStrategyTest` covers all four strategies including edge cases (BOGO's odd-quantity and single-unit cases, flat-amount capped at the subtotal). `PriceComponentDecoratorTest` proves stacking all three add-ons sums correctly and that wrap order doesn't change the total for these additive fees. `docs/adr/0012` includes real compiling-but-wrong code sketches of both broken alternatives (add-ons as Strategy, discounts as Decorator) rather than just describing them in prose, per the plan's requirement.

**Also extended per the now-standing convention:** detailed Javadoc, springdoc-openapi (Swagger UI + spec), and a new Postman folder (all four discount types, stacked add-ons, both validation failures) — the full collection across all four domain services now runs 46 requests / 77 assertions against the live 7-service stack with Newman, 0 failures.

### Phase 5 — Order Service (`order-service`) — the centerpiece
**Status: complete.** Built, tested (10/10 tests passing: 3 Saga scenarios — happy path,
payment-decline compensation, partial-reservation-failure compensation — a `REQUIRES_NEW`
audit-survives-rollback proof, a live Kafka partitioning proof, a `CallerRunsPolicy`
executor proof, a priority-queue proof, and 2 controller tests), and verified running
live end-to-end against the full stack (config-server,
discovery-server, api-gateway, inventory-service, pricing-service, order-service, plus
Redis and a 3-broker Kafka cluster) — a real checkout completed through every saga step
with its outbox event genuinely consumed off `order-events`, and a real payment-decline
compensation confirmed by re-reading inventory before/after. One real bug surfaced only
by live verification (not caught by any test in isolation): `OrderController.getById`
threw `LazyInitializationException` until fixed with the same `@EntityGraph` technique
ADR 0007 established in catalog-service — a good example of why "start the service and
hit it" catches things unit/integration tests alone don't.
**Concepts:** Distributed Transactions (*Saga Pattern*, *Compensating Transactions*), Transactions (*Propagation REQUIRED/REQUIRES_NEW*), Data Consistency (*DB + Messaging Atomicity*), Producer Architecture (*Acks & Durability*), Event Driven Systems (*Ordering & Partitioning*), Thread Pools (*ExecutorService*, *Rejection Policies*), Data Structures (*Choosing the Right DS* — priority queue).
**Concrete work:**
- **Saga orchestrator** ✅: `OrderSagaOrchestrator` drives Reserve-Inventory → Charge-Payment → Create-Shipment (stub); on failure at any step past the point the order row exists, releases whatever inventory was already reserved, in reverse order — implemented as an explicit state machine (not framework magic), so the compensation path is visible and testable. Payment now calls the real payment-service (Phase 6, below) via a Eureka-routed `PaymentClient`; shipping remains an in-process stub (`ShippingClient` that always succeeds) until Phase 7 builds the real service. See `docs/adr/0014-saga-orchestration.md`.
- **Propagation** ✅: order writes use the default `REQUIRED` transaction; the audit-trail write (`OrderAuditLog`) runs in `REQUIRES_NEW` specifically so it survives a rollback of the main order transaction — `OrderAuditServiceTest.auditRowSurvivesRollbackOfTheSurroundingTransaction` proves the audit row exists even when its caller's transaction rolls back.
- **Transactional Outbox** ✅: order row + `outbox_event` row written in the *same* local transaction (`OrderService.completeOrder`); a scheduled poller (`OutboxPoller`, not CDC) publishes to Kafka afterward — this is the concrete answer to "DB + messaging atomicity" (no dual-write between Postgres and Kafka). See `docs/adr/0015-transactional-outbox-and-producer-config.md`.
- **Producer config** ✅: `acks=all`, `enable.idempotence=true`, bounded retries with backoff — same ADR as above justifies the throughput cost against the durability guarantee.
- **Partitioning** ✅: topic keyed by `customerId` so all of one customer's order events land on the same partition and preserve order; `OrderEventPartitioningTest` proves this against the real 3-broker, 6-partition cluster with 4 customers' interleaved events.
- **ExecutorService + rejection policy** ✅: checkout requests run through a bounded `ThreadPoolExecutor` (`ArrayBlockingQueue` + `CallerRunsPolicy`) rather than directly on the request thread; `CheckoutExecutorPolicyTest` proves the bounded-saturation → caller-runs behavior deterministically with latches, not timing. See `docs/adr/0016-checkout-executor-policy.md`.
- **PriorityQueue** ✅: expedited orders surfaced ahead of standard ones in `FulfillmentDispatchQueue`, backed by `PriorityBlockingQueue` (not a hand-rolled lock around a plain `PriorityQueue` — the JDK already provides this). `FulfillmentDispatchQueueTest` proves both the ordering and thread-safety under concurrent producers. See `docs/adr/0017-fulfillment-dispatch-priority-queue.md`.

### Phase 6 — Payment Service (`payment-service`)
**Status: complete.** Built, tested (4/4 tests passing: a CircuitBreaker test proving 5
forced gateway failures open the circuit and a subsequent normal call fails fast with
`CallNotPermittedException` before ever reaching the gateway logic, and a Bulkhead
isolation test proving a 6-call, 2-second-latency flood of `fraudCheck`'s pool — 4
accepted, 2 genuinely rejected — never slows down concurrent `paymentGateway` calls),
and verified running live end-to-end: a real checkout through order-service actually
called payment-service over the network (confirmed by a real `payments` row in
`payment_db`), and the circuit was opened and recovered live by hand — 5 real forced
gateway-failure calls opened it, a normal call failed fast with 503, and after the
tuned 5s `wait-duration-in-open-state`, a half-open trial call succeeded and closed it
again. order-service's `PaymentClient` stub (Phase 5) was replaced with a real
Eureka-routed HTTP client; `OrderSagaOrchestrator` now compensates on any
payment-service infrastructure failure (bulkhead full, circuit open, gateway call
failed), not just a business decline. See docs/adr/0018 for the full tuning writeup,
including a genuinely-reproduced Resilience4j surprise (`@Bulkhead(type = THREADPOOL)`
never throws synchronously on rejection — it completes the returned future
exceptionally instead — which the first draft of the bulkhead test got wrong before
being fixed).
**Concepts:** Resilience (*Circuit Breaker*, *Bulkhead Pattern*).
**Concrete work:**
- **CircuitBreaker** ✅: Resilience4j `CircuitBreaker` around the simulated external
  payment gateway call (`PaymentGatewayClient`); `PaymentGatewayCircuitBreakerTest`
  forces the breaker open under injected failures and proves a subsequent call fails
  fast (`CallNotPermittedException`) instead of hanging — and order-service's Saga
  (`OrderSagaOrchestrator`) treats that exactly like a payment failure, compensating
  and cancelling the order.
- **Bulkhead** ✅: two separate `ThreadPoolBulkhead`s — `paymentGateway` (4 core/max,
  queue 4) and `fraudCheck` (2 core/max, queue 2) — isolating the gateway's thread pool
  from the fraud-check thread pool so a slow fraud vendor can't starve payment
  capacity; `PaymentGatewayBulkheadIsolationTest` saturates `fraudCheck` with slow
  calls and proves `paymentGateway` calls still complete quickly on their own pool.

### Phase 7 — Shipping Service (`shipping-service`)
**Status: complete.** Built, tested (7/7 tests passing across shipping-service and
order-service's new listener test), and verified running live end-to-end: a real
checkout through order-service now returns `PAYMENT_CHARGED` synchronously, requests
shipment over Kafka, and completes to `COMPLETED` asynchronously a moment later — a
real `Shipment` row was confirmed in `shipping_db`. The failure path was verified live
too: a `SIMULATE-SHIPPING-FAILURE` checkout exhausted shipping-service's retries,
landed on `shipment-requests.DLT`, emitted a `SHIPMENT_FAILED` event, and
order-service compensated — releasing inventory and **genuinely refunding the
payment** (confirmed `REFUNDED` in `payment_db`), with a complete, readable audit
trail. See docs/adr/0019 for the full design, including a genuinely-reproduced Kafka
test-isolation bug (a shared, fixed consumer group id across differently-configured
Spring test contexts let one context's real, unmocked client silently process
another's test message) fixed by giving `OrderShipmentEventListenerTest` its own
throwaway topic, the same convention `OrderEventPartitioningTest` established.
**Concepts:** Distributed Transactions (Saga participant continued), Event Driven Systems (*Kafka Listener Configuration*).
**Concrete work:**
- **`@KafkaListener` with explicit concurrency, retry, and dead-letter-topic** ✅:
  `ShipmentRequestListener` consumes `shipment-requests` (concurrency matching its
  3-partition topic) via a `DefaultErrorHandler` with `ExponentialBackOff`, wired
  through an explicit `ConcurrentKafkaListenerContainerFactory` bean. Exhausted
  retries both dead-letter the poison message (`shipment-requests.DLT`, ops-level
  recovery) **and** emit a distinct `SHIPMENT_FAILED` business event to
  `shipment-events` — proven as two independently-checked outcomes by
  `ShipmentRequestListenerTest`, since a DLT publish alone would leave
  order-service with no way to learn the request failed.
- **Shipment creation as the (now async) final saga step** ✅: order-service's
  `OrderSagaOrchestrator.checkout` requests shipment via its transactional outbox
  (the same atomic pattern as every other step, docs/adr/0015) and returns at
  `PAYMENT_CHARGED` — shipment creation genuinely happens out-of-band, not a
  synchronous call standing in for one. `OrderShipmentEventListener` (order-service's
  own `@KafkaListener`, its first) reacts to shipping-service's eventual outcome.
- **Compensation wired back into the orchestrator** ✅: `compensateAfterShipmentFailure`
  releases every reserved line item's inventory (in reverse order, reusing the same
  logic as every earlier compensation path) **and calls payment-service's new
  `/api/payments/refund`** — new in this phase, since by the time shipment can fail,
  payment has already fully succeeded. `shipping-service`'s own `POST
  /api/shipments/{id}/cancel` is the literal "compensation (cancel shipment)"
  primitive the concept checklist names — a real, tested endpoint, though this
  project's own Saga never calls it automatically (a failed shipment *request* never
  created a shipment to cancel; see docs/adr/0019 for the reasoning).

### Phase 8 — Notification Service (`notification-service`)
**Concepts:** Consumer Architecture (*Consumer Groups*, *Consumer Rebalancing*, *Offset Management & Acknowledgements*), Async Processing (*Async Execution*, *Virtual Threads*), Event Driven Systems (*Event Driven Design Principles*).
**Concrete work:**
- Run 3 instances in the same consumer group; scale one down mid-load-test and capture the rebalance in logs/metrics; document `partition.assignment.strategy` choice (range vs cooperative-sticky) and why cooperative-sticky avoids the "stop-the-world" rebalance pause.
- Manual ack (`AckMode.MANUAL`) — ack only after email/SMS actually sent, not on message receipt — with an idempotency key so a re-delivered message after a crash-before-ack doesn't double-send.
- `@Async` for fire-and-forget low-priority notifications (order-confirmation email) vs a **virtual-thread-per-task executor** (`Executors.newVirtualThreadPerTaskExecutor()`) for the high-fan-out case (marketing blast to 100k subscribers) — benchmark comparing platform-thread pool vs virtual threads on this I/O-bound workload, written up in an ADR.
- ADR: choreography (services react to events independently, as here) vs orchestration (Phase 5's saga) — why this system uses **both**, deliberately, and where the line is drawn.

### Phase 9 — Bulk Import Service (`bulk-import-service`)
**Concepts:** IO (*Streaming vs In-Memory*, *BufferedReader*, *Java NIO*, *Memory-Mapped Files*).
**Concrete work:**
- Merchant bulk product upload (multi-GB CSV): naive `Files.readAllLines()` version first (OOM on a large file, shown deliberately), then a `BufferedReader`/line-streaming rewrite with backpressure into the batch pipeline (Phase 10).
- Drop-folder ingestion using `java.nio.file.WatchService` + `FileChannel` for the file move/copy instead of blocking `java.io` streams.
- A large order-history export feature built on `MappedByteBuffer` (memory-mapped file) for fast random-access writes vs a sequential streamed write — benchmark and ADR on when memory-mapping actually wins (large random access) vs when it's needless complexity (sequential write, where plain buffered streaming already saturates disk I/O).

### Phase 10 — Batch Service (`batch-service`, Spring Batch)
**Concepts:** Batch Architecture (*Job/Step/Reader/Processor/Writer*), Batch Processing (*Chunk Processing*, *Transaction Management*, *Partitioning*, *Parallel Processing*, *Large Volume Updates*, *Event Driven Batch*).
**Concrete work:**
- Nightly settlement job: `ItemReader` (JDBC cursor over `orders`) → `ItemProcessor` (aggregate + tax calc) → `ItemWriter` (settlement table + report file), chunk size tuned and load-tested.
- Chunk-level transaction boundaries: prove a mid-chunk failure rolls back only that chunk, not the whole job (job restarts from the last committed chunk).
- **Partitioned** step: settlement partitioned by region, each partition its own thread/JVM-local `TaskExecutor`, for **parallel processing** — measure wall-clock improvement vs single-threaded step.
- Bulk price-update job feeding off Phase 9's ingested CSV — millions of SKU rows updated via chunked batch writes, not one-row-at-a-time JPA saves.
- **Event-driven batch trigger**: a Kafka `EndOfDayEvent` (rather than a cron trigger) launches the settlement `Job` via `JobLauncher` — ties batch back into the event-driven backbone instead of being a purely time-scheduled island.

### Phase 11 — Cross-cutting senior-engineering practices
These aren't a service — they're artifacts produced *about* the system, which is where the four "soft" rows in the sheet actually get exercised:

| Concept | Artifact |
|---|---|
| System Design → *Trade-off Analysis* | `docs/system-design.md` — orchestration vs choreography, sync vs async checkout, monolith-vs-microservice boundary for this domain, consistency-vs-availability calls made per service |
| System Design → *Scalability Thinking* | Same doc: what scales horizontally with zero coordination (catalog, notification) vs what needs partition-key discipline (order, inventory) vs what's a single logical bottleneck by design (inventory's authoritative stock count) |
| Problem Solving → *Debugging Approach* | `docs/engineering-practices/debugging-playbook.md`, exercised for real: a bug is deliberately seeded (e.g., a race reintroduced into inventory-service), and the fix is done following the playbook (reproduce → isolate → hypothesize → instrument → fix → regression test), with the actual investigation notes kept as the worked example |
| Ownership → *Production Incident Handling* | `docs/runbooks/incident-kafka-consumer-lag.md` — a simulated incident (poison-pill message spikes consumer lag on `order-events`) run against the real Compose stack, with a timeline, mitigation (DLT reroute), and postmortem written up |
| Communication → *Technical Communication* | The ADR set itself (`docs/adr/*`), written throughout Phases 0–10, is the deliverable — not retrofitted at the end |

---

## 4. Repo layout

Root is the repo itself (`e:\Assignments\Learnings`) — no wrapping project folder.
✅ = exists today; everything else is added phase by phase.

```
pom.xml                        ✅ Maven parent — <modules> gains one line per phase
docker-compose.yml              ✅ Redis (Phase 2) + 3-broker Kafka KRaft cluster (Phase 5)
.env / .env.example / .gitignore ✅
db/init/01-create-databases.sql ✅ dormant — leftover from the superseded Dockerized-Postgres approach
docs/
  adr/                           ✅ 0001-0027 so far (Maven, config-server profile,
                                    native Postgres, Eureka self-preservation, Flyway,
                                    keyset pagination, N+1 fix, config-client gap,
                                    inventory concurrency control, SKU admission gate,
                                    cart ConcurrentHashMap choice, Strategy vs Decorator,
                                    Kafka replication/durability, Saga orchestration,
                                    transactional outbox + producer config, checkout
                                    executor policy, fulfillment dispatch PriorityQueue,
                                    CircuitBreaker/Bulkhead tuning, async shipment step
                                    + Kafka listener error handling, notification
                                    consumer group + cooperative-sticky rebalancing,
                                    manual ack + Redis-backed idempotency, virtual
                                    threads vs platform thread pool, choreography for
                                    notification-service, streaming vs in-memory bulk
                                    CSV ingestion, memory-mapped vs sequential
                                    order-history export, batch architecture +
                                    cross-service datasources + restart semantics,
                                    settlement partitioning + event-driven trigger)
  system-design.md                ✅ Phase 11 — trade-off analysis + scalability thinking, citing real ADRs/numbers
  engineering-practices/debugging-playbook.md ✅ Phase 11 — six-step playbook, exercised for real on a genuine reintroduced inventory-service regression
  runbooks/incident-kafka-consumer-lag.md     ✅ Phase 11 — real live-simulated poison-pill incident, real fix verified live
config-server/                  ✅ Phase 0
discovery-server/               ✅ Phase 0
api-gateway/                    ✅ Phase 0
catalog-service/                ✅ Phase 1
cart-service/                   ✅ Phase 2 — built after inventory-service, once Docker/Redis were ready
inventory-service/              ✅ Phase 3 — built ahead of Phase 2, needs only Postgres
pricing-service/                ✅ Phase 4 — pure computation, no persistence at all
order-service/                  ✅ Phase 5 — the Saga orchestrator, transactional outbox, and this repo's first Kafka producer
payment-service/                ✅ Phase 6 — Resilience4j CircuitBreaker + two isolated ThreadPoolBulkheads
shipping-service/                ✅ Phase 7 — @KafkaListener with retry/backoff/dead-letter-topic, the Saga's first async step
notification-service/           ✅ Phase 8 — independent choreography consumer, cooperative-sticky rebalancing, Redis idempotency, virtual threads
bulk-import-service/            ✅ Phase 9 — streaming/backpressured CSV ingestion (naive OOM proven then fixed), drop-folder watcher, mmap vs sequential export
batch-service/                  ✅ Phase 10 — chunk-oriented settlement Job (restartable, partitioned), bulk price-update, event-driven (Kafka) + cron triggers
concepts.md                     ✅
implementation_plan.md          ✅
prompt.md                       ✅
scripts.md                      ✅
README.md                       ✅
```

---

## 5. Full concept → implementation traceability

| Sheet category | Sheet item | Landed in | Status |
|---|---|---|---|
| Consumer Architecture | Consumer Groups | notification-service, Phase 8 | Implemented |
| Consumer Architecture | Consumer Rebalancing | notification-service, Phase 8 | Implemented |
| Consumer Architecture | Offset Management & Acknowledgements | notification-service, Phase 8 | Implemented |
| Producer Architecture | Producer Acks & Durability | order-service, Phase 5 | Implemented |
| Producer Architecture | Replication, Leader/Follower | Kafka cluster config, Phase 0 (landed in Phase 5) | Implemented |
| Event Driven Systems | Ordering & Partitioning | order-service, Phase 5 | Implemented |
| Event Driven Systems | Kafka Listener Configuration | shipping-service, Phase 7 | Implemented |
| Event Driven Systems | Event Driven Design Principles | notification-service ADR, Phase 8 | Implemented |
| Spring Core | Conditional Beans | catalog-service, Phase 1 | Implemented |
| Spring Core | Profiles & Configuration | catalog-service + all services, Phase 1/0 | Implemented |
| Spring Cloud | Config Server | config-server, Phase 0 | Implemented |
| Resilience | Circuit Breaker | payment-service, Phase 6 | Implemented |
| Resilience | Bulkhead Pattern | payment-service, Phase 6 | Implemented |
| Distributed Transactions | Saga Pattern | order-service, Phase 5 | Implemented |
| Distributed Transactions | Compensating Transactions | order-service/payment/shipping, Phase 5–7 | Implemented |
| Async Processing | Async Execution | notification-service, Phase 8 | Implemented |
| Async Processing | Virtual Threads | notification-service, Phase 8 | Implemented |
| Transactions | Isolation Levels | inventory-service, Phase 3 | Implemented |
| Transactions | Dirty Reads | inventory-service, Phase 3 | Implemented |
| Transactions | Propagation (REQUIRED/REQUIRES_NEW) | order-service, Phase 5 | Implemented |
| Data Consistency | DB + Messaging Atomicity | order-service (outbox), Phase 5 | Implemented |
| JPA/Hibernate | Custom Queries | catalog-service, Phase 1 | Implemented |
| JPA/Hibernate | N+1 Problem | catalog-service, Phase 1 | Implemented |
| JPA/Hibernate | Fetch Strategies | catalog-service, Phase 1 | Implemented |
| Database Design | Pagination | catalog-service, Phase 1 | Implemented |
| Thread Safety | Synchronization | inventory-service, Phase 3 | Implemented |
| Thread Safety | ReentrantLock | inventory-service, Phase 3 | Implemented |
| Thread Pools | ExecutorService | order-service, Phase 5 | Implemented |
| Thread Pools | Rejection Policies | order-service, Phase 5 | Implemented |
| Concurrency Design | Shared Resources | inventory-service ADR, Phase 3 | Implemented |
| Concurrency Design | Concurrent Programming | cart-service, Phase 2 | Implemented |
| Batch Architecture | Job/Step/Reader/Processor/Writer | batch-service, Phase 10 | Implemented |
| Batch Processing | Chunk Processing | batch-service, Phase 10 | Implemented |
| Batch Processing | Transaction Management | batch-service, Phase 10 | Implemented |
| Batch Processing | Partitioning | batch-service, Phase 10 | Implemented |
| Batch Processing | Parallel Processing | batch-service, Phase 10 | Implemented |
| Batch Processing | Large Volume Updates | batch-service, Phase 10 | Implemented |
| Batch Processing | Event Driven Batch | batch-service, Phase 10 | Implemented |
| Collections | HashMap Internals | — | **Not implemented — see concepts.md** |
| Collections | Collision Handling | — | **Not implemented — see concepts.md** |
| Collections | ConcurrentHashMap | cart-service / inventory-service, Phase 2/3 | Implemented |
| Data Structures | Choosing the Right DS | pricing/cart/order ADRs, Phase 2/5 | Implemented |
| Behavioral Patterns | Strategy Pattern | pricing-service, Phase 4 | Implemented |
| Structural Patterns | Decorator Pattern | pricing-service, Phase 4 | Implemented |
| Design Decisions | Strategy vs Decorator | pricing-service ADR, Phase 4 | Implemented |
| IO | Streaming vs In-Memory | bulk-import-service, Phase 9 | Implemented |
| IO | BufferedReader | bulk-import-service, Phase 9 | Implemented |
| IO | Java NIO | bulk-import-service, Phase 9 | Implemented |
| IO | Memory Mapped Files | bulk-import-service, Phase 9 | Implemented |
| System Design | Trade-off Analysis | docs/system-design.md, Phase 11 | Implemented (doc artifact) |
| System Design | Scalability Thinking | docs/system-design.md, Phase 11 | Implemented (doc artifact) |
| Problem Solving | Debugging Approach | docs/engineering-practices/, Phase 11 | Implemented (doc artifact) |
| Ownership | Production Incident Handling | docs/runbooks/, Phase 11 | Implemented (doc artifact) |
| Communication | Technical Communication | docs/adr/*, throughout | Implemented (doc artifact) |

Two rows — **HashMap Internals** and **Collision Handling** — are genuinely JDK internals rather than an app-level design choice you implement; they're covered in [concepts.md](concepts.md) instead, with a pointer back to the `ConcurrentHashMap` usages (Phase 2/3) that depend on understanding them.

---

## 6. How to work this plan

1. Pick one phase at a time, top to bottom — later phases lean on earlier services (order-service needs inventory/pricing/catalog to exist first).
2. For every ADR-flagged decision, write the ADR *before* writing the code — it should be able to fail review on its own merits.
3. Each phase's "senior assessment" line is the definition of done — not "tests pass," but "would this survive a staff engineer's review."
