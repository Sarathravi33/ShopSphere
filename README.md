# ShopSphere

A learning-by-building e-commerce microservices platform — each service exists to give
one concrete, production-shaped implementation of a specific Spring Boot / Kafka /
concurrency / batch concept, rather than a toy demo. The full concept-to-service map
lives in [implementation_plan.md](implementation_plan.md); this file covers the
platform itself — what it is, how it's wired, and how to run it.

**Status: Phase 0 (Foundation) mostly complete.** `config-server`, `discovery-server`,
and `api-gateway` exist, build, and have been verified running together end-to-end.
Kafka (3-broker) and Redis are the one remaining Phase 0 piece, deferred until Docker
Desktop finishes installing — nothing built so far depends on them. No domain service
(catalog, cart, order, etc.) exists yet — that starts at Phase 1.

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
                  (Phase 1)     (Phase 2)      (Phase 4)        (Phase 3)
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
- **The gateway's routing is currently 100% discovery-locator auto-routing**
  (`/​<service-id>/**`) — there are no explicit routes yet. That's intentional for
  Phase 0 (nothing to route to yet) and is called out in `implementation_plan.md` as
  something Phase 1 replaces with real routes.
- **Kafka/Redis are not yet part of this repo's runnable stack.** `docker-compose.yml`
  is a placeholder until Docker Desktop is confirmed installed; nothing implemented so
  far depends on them.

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
   `<module>/target/` for each of `config-server`, `discovery-server`, `api-gateway`.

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

To stop everything, `Ctrl+C` each terminal (or `pkill -f <jar-name>`).

There is no domain service to actually route traffic to yet — once `catalog-service`
(Phase 1) exists, this section will gain a "try the full request path" walkthrough.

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
- `docs/adr/` — architecture decision records; Phase 0 so far has
  [0001 (Maven build)](docs/adr/0001-maven-multi-module-build.md),
  [0002 (config-server native profile)](docs/adr/0002-config-server-native-profile.md),
  [0003 (native Postgres)](docs/adr/0003-postgres-native-install-for-local-dev.md), and
  [0004 (Eureka self-preservation)](docs/adr/0004-eureka-single-node-self-preservation.md)
