# 0026. Batch architecture: read-only cross-service datasources, chunk restart semantics, and where a batch job's output stops

## Context
Phase 10's concept checklist asks for a real Spring Batch chunk-oriented Job/Step
architecture: a nightly settlement job reading `orders` directly via
`JdbcCursorItemReader`, proof that chunk-level transaction boundaries are real (a
mid-chunk failure rolls back only that chunk, and the job restarts from the last
committed one), and a bulk price-update job consuming bulk-import-service's staged
rows (Phase 9) to update "millions of SKU rows." Both source tables belong to other
services' own databases (`order_db`, `bulk_import_db`) — every prior phase in this
project has enforced strict one-database-per-service isolation, so batch-service
reading them directly needed a deliberate decision, not a silent exception.

## Decision — two read-only secondary datasources, one primary
batch-service has three `DataSource` beans: `batchDataSource` (its own `batch_db`,
`@Primary` — Spring Boot's Flyway and Spring Batch `JobRepository` auto-configuration
both wire against whichever datasource is primary) and two non-primary, read-only
beans, `orderSourceDataSource` (`order_db`) and `bulkImportSourceDataSource`
(`bulk_import_db`), wired directly into `JdbcCursorItemReader` beans — never into a
JPA repository, and this service never issues a single `INSERT`/`UPDATE`/`DELETE`
against either.

**Why this is a legitimate exception, not a violation of the project's own rule:** a
nightly settlement/reporting job reading another service's data directly is one of
the few genuinely common real-world cases for crossing a service's database boundary
on the read side — the alternative is order-service exposing a paginated bulk-export
API purely to serve this one downstream job, which is both slower (network + JSON
serialization overhead over millions of rows) and creates an equally real coupling
(order-service's API shape now has to accommodate batch-service's specific pull
pattern). A read-replica-style reporting connection is the standard real-world
compromise; this project doesn't have an actual replica, so a read-only connection to
the primary stands in for one, clearly labeled and never written to.

## Decision — batch-service's own tables get Flyway; Spring Batch's own tables get `initialize-schema: always`
`settlement` and `product_price_snapshot` are this service's own domain tables,
migrated via Flyway like every other service (docs/adr/0005). Spring Batch's own
metadata tables (`BATCH_JOB_INSTANCE`, `BATCH_STEP_EXECUTION`, etc.) are initialized
via `spring.batch.jdbc.initialize-schema: always` instead — framework-owned
bookkeeping, not application domain data, so this doesn't contradict ADR 0005's
Hibernate-`ddl-auto` rule (which was about *this project's own* domain schema, not a
well-tested official framework schema script). `spring.batch.job.enabled: false` is
set explicitly — Spring Boot auto-runs every discovered Job on startup otherwise, a
well-known gotcha that would launch settlement/price-update jobs the instant the
service boots, not when a Kafka event, cron fallback, or manual call actually asks
for it.

## Decision — no `RunIdIncrementer` on the settlement jobs
`settlementJob` and `partitionedSettlementJob` use `fromDate`/`toDate`/`settlementRun`
as their sole identifying `JobParameters` — no incrementer. This is what makes
restart possible at all: an incrementer makes every launch a distinct `JobInstance`,
so a *failed* instance could never be resumed, only ever re-attempted as a brand-new
one starting from scratch. The bulk price-update job, by contrast, *does* rely on a
fresh instance per launch (a unique `triggeredAt` parameter) — it has no specific
failed run to resume; every launch is meant to reprocess the current full backlog of
staged rows, and its writer is an idempotent upsert, so reprocessing is harmless.

## Real, reproduced restart evidence
`SettlementJobRestartTest` seeds 9 orders (chunk size 3 → 3 chunks) with a
deterministic failure sentinel (`FORCE-SETTLEMENT-FAILURE`, same pattern as
`PaymentGatewayClient`'s and shipping's sentinels) on the 5th order, in chunk 2:
- **First run**: fails with `BatchStatus.FAILED`. Querying `settlement` immediately
  after shows **exactly 3 rows** — chunk 1's orders, genuinely committed, not rolled
  back with the rest of the job.
- **Fix + restart**: after updating the poison order's `customer_id`, re-launching
  with the **identical** `JobParameters` resumes the same `JobInstance`. The log shows
  `settlementStep` completing in single-digit milliseconds on the retry — direct
  evidence the reader skipped the 3 already-read rows (via
  `JdbcCursorItemReader`'s built-in `ExecutionContext`-backed read-count restart,
  inherited from `AbstractItemCountingItemStreamItemReader`) rather than re-scanning
  from the start.
- **Final state**: exactly 9 settlement rows, no duplicates — the unique index on
  `(order_id, settlement_run)` would have thrown had chunk 1 been reprocessed and
  re-inserted.

## Decision — partition by order-id range, not "region"
The concept checklist's example was partitioning "by region." `orders` has no region
column, and adding one purely to serve this downstream reporting job would mean
modifying order-service's own domain model for batch-service's convenience —
exactly the kind of cross-service coupling this project has avoided everywhere else.
`OrderIdRangePartitioner` splits the order-id space (queried via `MIN`/`MAX` over the
same date-range filter the reader uses) into `gridSize` contiguous ranges instead —
the standard Spring Batch textbook substitute, and it preserves the actual concept
under test (a partitioned step, independent worker threads, a real measured
wall-clock difference — see docs/adr/0027) without inventing a fake business
dimension.

## Decision — the bulk price-update job's output stays inside batch-service
`product_price_snapshot` lives in `batch_db`, not catalog-service's real `products`
table. Applying this snapshot to the actual catalog is a distinct, deliberately
out-of-scope step (an event catalog-service would consume, or a dedicated
catalog-service endpoint) — batch-service reading another service's data is the
documented exception above; batch-service *writing into* another service's database
would be the actual violation this project has avoided everywhere else, and building
a new catalog-service write endpoint just to unblock this phase would be scope creep
onto a service Phase 10 isn't supposed to be touching.

## Consequences
- batch-service is the first service in this project with more than one datasource,
  and the first where a datasource is explicitly read-only by convention (not
  enforced by a database-level permission — a real production system would want a
  genuinely read-only DB role for `orderSourceDataSource`/`bulkImportSourceDataSource`,
  which this local-dev setup doesn't configure).
- A future phase that wants to actually apply `product_price_snapshot` to
  catalog-service's real catalog has a clear, already-identified integration point,
  not an ambiguous one.
- `settlement`'s unique index on `(order_id, settlement_run)` is what makes the
  restart test's "no duplicates" claim verifiable, not just assumed.

## Alternatives rejected
- **order-service exposes a paginated bulk-export REST endpoint for settlement
  instead of a direct read-only datasource**: rejected — slower at scale, and still a
  real coupling (order-service's API now has to accommodate this specific pull
  shape) dressed up as looser coupling.
- **Add a `region` column to `orders`**: rejected — modifies another service's schema
  for this job's convenience; ID-range partitioning demonstrates the same underlying
  concept without it.
- **Write the bulk price-update job's output directly into catalog-service's
  `products` table**: rejected — the one cross-service boundary this project has
  never crossed in either direction; a legitimate read-side exception is not license
  for a write-side one.
- **`RunIdIncrementer` on the settlement jobs "to keep things simple"**: rejected —
  would make the restart-from-failure exercise this ADR exists to prove impossible by
  construction.
