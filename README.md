# ShopSphere

A learning-by-building e-commerce microservices platform — each service exists to give
one concrete, production-shaped implementation of a specific Spring Boot / Kafka /
concurrency / batch concept, rather than a toy demo. The full concept-to-service map
lives in [implementation_plan.md](implementation_plan.md); this file covers the
platform itself — what it is, how it's wired, and how to run it.

**Status: Phase 0 (Foundation) mostly complete; Phase 1 (catalog-service) complete;
Phase 3 (inventory-service) complete.** `config-server`, `discovery-server`,
`api-gateway`, `catalog-service`, and `inventory-service` exist, build, and have been
verified running together end-to-end. Kafka (3-broker) and Redis are the one remaining
Phase 0 piece, deferred until Docker Desktop finishes installing.
**Phase 2 (cart-service) is deliberately skipped for now** — it needs Redis — and Phase
3 was built out of order instead, since inventory-service only needs Postgres. Nothing
in inventory-service depends on cart-service existing; Phase 2 will be picked up once
Docker Desktop is confirmed ready.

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
               ✅ (Phase 1)   (Phase 2,       (Phase 4)        ✅ (Phase 3)
                              deferred:
                              needs Redis)
                     │             │             │               │
                     └──────┬──────┴──────┬──────┴───────┬───────┘
                            ▼             ▼               ▼
                      order-service ──► payment-service ──► shipping-service
                       (Phase 5, Saga orchestrator)  (Phase 6)      (Phase 7)
                            │
                      Kafka: order-events / payment-events / shipping-events
                            │
                      ┌─────┴──────┐
                      ▼            ▼
            notification-service  batch-service (Spring Batch, event-triggered)
                 (Phase 8)              ▲          (Phase 10)
                                  bulk-import-service (Phase 9)
```

Every box other than config-server/discovery-server/api-gateway is its own deployable
Spring Boot module with its own Postgres database (except `cart-service`, which uses
Redis, and `notification-service`, which is stateless). See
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
- **Java 21** (LTS) — required specifically for virtual threads used later
  (notification-service, Phase 8).
- **Spring Boot 3.2.5**, **Spring Cloud 2023.0.3** — pinned in the parent `pom.xml`;
  every module inherits these, don't override per-module.
- **Maven** multi-module build (not Gradle) — a deliberate, simple choice; see root
  `pom.xml` for the module list and
  [docs/adr/0001-maven-multi-module-build.md](docs/adr/0001-maven-multi-module-build.md).
- **PostgreSQL**, not MySQL — chosen for closer-to-real isolation-level/locking
  semantics needed by the concurrency exercises in Phase 3 and the transactional
  outbox pattern in Phase 5.
- **Postgres runs on your native local install**, not in Docker — deliberately, because
  the native instance was already set up and populated via `scripts.md` before Docker
  Compose's Postgres service was introduced. `docker-compose.yml` currently defines no
  services (`services: {}`) as a result. See
  [docs/adr/0003-postgres-native-install-for-local-dev.md](docs/adr/0003-postgres-native-install-for-local-dev.md).
- **Docker Desktop is being installed** on this machine for Kafka and Redis, needed
  starting Phase 2/3 — not required for anything that exists today (Phase 0/1 need only
  Java, Maven, and Postgres).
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
- **Kafka/Redis are not yet part of this repo's runnable stack.** `docker-compose.yml`
  is a placeholder until Docker Desktop is confirmed installed; nothing implemented so
  far depends on them.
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

---

## 4. Setup

### Prerequisites
- Java 21 (JDK) — `java -version` should report 21.x
- Maven 3.9+ — `mvn -version`
- PostgreSQL installed natively, with the ShopSphere role/databases created — follow
  [scripts.md](scripts.md) if you haven't already (§1 DDL, then §2 to verify)
- Docker Desktop — only needed once you reach Phase 2/3 (Kafka, Redis); not required
  for anything below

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
   `catalog-service`, `inventory-service`.

   To run catalog-service's or inventory-service's tests (both hit the real native
   Postgres install, no mocks/Testcontainers — see `scripts.md`), the Postgres env
   vars must be in your shell first: `set -a && source .env && set +a && mvn -pl
   catalog-service,inventory-service test` (bash). Without `POSTGRES_ADMIN_PASSWORD`
   set, the tests fail fast with a clear placeholder-resolution error rather than
   silently using some default. inventory-service's concurrency tests take a few
   seconds each — they're firing real concurrent threads at real Postgres
   transactions, not mocking anything.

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

To stop everything, `Ctrl+C` each terminal (or `pkill -f <jar-name>`).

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

### API documentation (Swagger / OpenAPI)

Both catalog-service and inventory-service serve a generated OpenAPI 3 spec — nothing
hand-maintained separately; it's built from the `@Tag`/`@Operation`/`@Schema`
annotations on the controllers/DTOs, so it can't drift out of sync with the actual code
the way a hand-written spec can.

- Catalog Swagger UI: http://localhost:8082/swagger-ui/index.html (spec: `/v3/api-docs`)
- Inventory Swagger UI: http://localhost:8084/swagger-ui/index.html (spec: `/v3/api-docs`)

### Postman collection

[postman/ShopSphere.postman_collection.json](postman/ShopSphere.postman_collection.json)
(+ [postman/ShopSphere.postman_environment.json](postman/ShopSphere.postman_environment.json))
covers every HTTP scenario both services currently support — infra health checks,
product create (success/duplicate-409/validation-400), search with each filter, keyset
pagination across two pages (chained via a captured `nextCursor`), get-by-sku
(found/404), the demo-order endpoint (seeded/404), inventory create/get/decrement
(success/insufficient-stock-409/not-found-404/validation-400), and requests routed
through the gateway's discovery-locator for both services. Every request has real
`pm.test` assertions, not just a saved call — import both files into Postman, or run
headlessly with [Newman](https://github.com/postmanlabs/newman):

```
npx newman run postman/ShopSphere.postman_collection.json -e postman/ShopSphere.postman_environment.json
```

Run folders top-to-bottom (or use the Collection Runner) — a few requests chain
variables from the one before (`testSku`, `productCursor`, `testInventorySku`). All
five services must be running first (§5); the whole collection (29 requests, 47
assertions) has been run against this exact stack and passes cleanly. (inventory's
actual *concurrency* correctness isn't and can't be meaningfully tested via Postman's
single-threaded requests — that's what `Inventory*ConcurrencyTest` is for, see above.)

---

## 6. Where to go next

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
- `docs/adr/` — architecture decision records:
  [0001 (Maven build)](docs/adr/0001-maven-multi-module-build.md),
  [0002 (config-server native profile)](docs/adr/0002-config-server-native-profile.md),
  [0003 (native Postgres)](docs/adr/0003-postgres-native-install-for-local-dev.md),
  [0004 (Eureka self-preservation)](docs/adr/0004-eureka-single-node-self-preservation.md),
  [0005 (Flyway over ddl-auto)](docs/adr/0005-flyway-over-hibernate-ddl-auto.md),
  [0006 (keyset vs offset pagination)](docs/adr/0006-keyset-vs-offset-pagination.md),
  [0007 (N+1 fix)](docs/adr/0007-n-plus-one-fix.md),
  [0008 (missing config-client dependency)](docs/adr/0008-config-client-dependency-gap.md),
  [0009 (inventory concurrency control)](docs/adr/0009-inventory-concurrency-control.md), and
  [0010 (SKU admission gate)](docs/adr/0010-sku-admission-gate.md)
