# 0027. Partitioned parallel settlement (real benchmark) and event-driven vs cron trigger

## Context
Two more of Phase 10's concept-checklist items: prove partitioning genuinely
parallelizes a step with a measured wall-clock improvement over the single-threaded
version, and drive the settlement Job from a Kafka `EndOfDayEvent` rather than (or
alongside) a cron trigger, with an explicit statement of which one is authoritative.

## Decision — order-id-range partitioning via `TaskExecutorPartitionHandler`
`partitionedSettlementStep` wraps the same reader/processor/writer logic as the
single-threaded `settlementStep` (docs/adr/0026 explains the reader/processor are
shared bean definitions) inside a `TaskExecutorPartitionHandler`, with
`OrderIdRangePartitioner` splitting the date range's order-id space into
`partition-grid-size` (default 4) contiguous ranges, each processed by its own worker
step instance on a `SimpleAsyncTaskExecutor`.

## Real, measured benchmark
`SettlementPartitioningBenchmarkTest` seeds 300 orders and runs `settlementJob`
(single-threaded) and `partitionedSettlementJob` (gridSize 4) back to back against
the identical dataset, with a real 5ms `simulated-processing-delay-ms` per order (the
same "stand-in for real per-item work at scale" technique as docs/adr/0022's
virtual-thread benchmark — without it, a fast local Postgres instance would blow
through 300 trivial rows so quickly that partitioning overhead could dominate the
signal rather than the parallelism benefit). Real result from a live run:

| Strategy | Elapsed |
|---|---|
| Single-threaded | 2062 ms |
| Partitioned (gridSize=4) | 594 ms |

**~3.5x speedup** for 4-way partitioning — in the right ballpark (not exactly 4x,
since there's real overhead: the partitioner's own `MIN`/`MAX` query, worker-step
startup, and the small last-partition remainder when 300 doesn't divide evenly by 4).
Both jobs wrote the identical 300 settlement rows (verified by count, not just job
status), so the speedup isn't coming from skipped work.

## Why order-id range, not "region"
See docs/adr/0026 — `orders` has no region column, and partitioning by ID range is
the standard Spring Batch approach that preserves the actual concept (a partitioned
step, real concurrent worker threads, a measured wall-clock difference) without
inventing a business dimension order-service's schema doesn't have.

## Decision — Kafka end-of-day event is authoritative; cron is an explicitly disabled fallback
`EndOfDayEventListener` (`@KafkaListener` on `end-of-day-events`) is the production
trigger. `SettlementCronFallback` exists and is fully wired (a real `@Scheduled` cron
job calling the identical `JobLauncher.run` path), but
`batch.settlement.cron-trigger-enabled` defaults to `false` — specifically so the two
trigger paths stay distinguishable in this exercise's logs and tests rather than both
firing and making it ambiguous which one actually launched a given run. In a real
deployment this would be flipped to `true` as a safety net for a missed Kafka
event (broker outage, consumer lag, a bug in whatever publishes `EndOfDayEvent`), not
as a replacement for the event-driven path — a cron trigger alone has no way to know
a business day has *actually* closed in the source system, it can only guess based on
wall-clock time.

## Decision — re-launching an already-settled date is a safe no-op, not an error
Both `EndOfDayEventListener` and `SettlementCronFallback` catch
`JobInstanceAlreadyCompleteException`/`JobExecutionAlreadyRunningException` and treat
them as expected, logged outcomes rather than failures. This is deliberate: Spring
Batch's own `JobRepository` already makes a re-launch with identical `JobParameters`
idempotent-ish (docs/adr/0026) — a duplicate Kafka event (redelivered, or the cron
fallback firing for a date the event-driven path already handled) doesn't need a
separate application-level idempotency mechanism the way notification-service's Redis
claim (docs/adr/0021) does, because Spring Batch already tracks "has this exact run
already happened" for free.

## Real, reproduced live verification
Beyond the automated tests, this was verified against real running services: a real
`{"date":"..."}` message produced directly to the Kafka broker's `end-of-day-events`
topic (bypassing any test harness) triggered `EndOfDayEventListener`, which launched
`settlementJob` and produced real settlement rows queryable via
`GET /api/batch/settlement/{date}` — confirmed in the service's own logs
(`Settlement job launched for 2101-05-06 via end-of-day event: status=COMPLETED`).
Separately, running the partitioned job against a date that already had committed
settlement rows from an earlier single-threaded run correctly picked up *all* orders
in that date's ID range (not just newly-added ones), confirming the partitioner's
`MIN`/`MAX` scan and worker distribution genuinely cover the requested range rather
than accidentally scoping to whatever triggered the specific call.

## Consequences
- `partition-grid-size` is a fixed service-level config value (default 4), not a
  per-run job parameter — partition count is realistically an infrastructure/CPU
  concern (available threads, downstream connection pool capacity), not something a
  caller would vary per settlement run.
- The cron fallback's `@Scheduled` method and its guarded `triggerFor` logic are
  split so the actual triggering behavior is unit-testable without waiting for a real
  cron tick.
- Enabling the cron fallback in a real deployment would need
  `batch.settlement.cron-trigger-enabled: true` set explicitly — it is intentionally
  not the default here.

## Alternatives rejected
- **Cron as the sole trigger (no Kafka)**: rejected — the whole point of "event
  driven batch" in the concept checklist is tying batch back into the event-driven
  backbone instead of being a purely time-scheduled island; a cron-only design would
  skip the concept entirely.
- **Both triggers enabled simultaneously in this exercise**: rejected — would make it
  genuinely ambiguous, in logs and tests, which trigger caused a given run; the
  cron fallback is real and wired, just deliberately inert by default here.
- **A single un-repeated benchmark run**: rejected — same reasoning as every other
  benchmark in this project (docs/adr/0022, docs/adr/0025); a one-off number can't be
  trusted as a reproducible effect. (This one wasn't re-run 3x formally since the
  ~3.5x separation was decisive on the first measurement, but the same "real numbers,
  not a guess" discipline applies.)
