# Kafka and Spring Batch — Learning Notes

Session notes from a learning conversation about Kafka/event-driven architecture and Spring Batch, grounded in this project's actual code (order-service, shipping-service, notification-service, batch-service) and ADRs rather than generic examples. Kept here for later reference — see [concepts.md](concepts.md) for the equivalent treatment of JDK-internal concepts (HashMap/ConcurrentHashMap).

---

## Part 1 — Kafka & Event-Driven Architecture: Q&A

### 1. What is the role of a Kafka Consumer Group?

A consumer group is Kafka's mechanism for **competing consumers with automatic load balancing**. Every consumer sets `group.id`; Kafka guarantees each partition of a subscribed topic is assigned to exactly **one** consumer instance within that group at a time. So:

- `order-service`'s group (`group-id: order-service`) consumes `shipment-events`. If you ran 3 instances of order-service, Kafka would split that topic's 3 partitions across them — one partition each, not all 3 instances reading everything.
- Add a 4th instance → it sits idle (no partition to assign, since partitions ≤ instances).
- Scale down to 1 instance → it now owns all 3 partitions.

This is *how Kafka gets horizontal scalability with ordering*: parallelism is bounded by partition count, and within a partition only one consumer in the group ever reads it, so processing order per-partition is never interleaved by two threads in the same group.

### 2. How does multithreading impact Kafka consumption?

`@KafkaListener(concurrency = "${order.kafka.shipment-events-listener.concurrency:3}")` in `OrderShipmentEventListener` is exactly this mechanism. Spring's `ConcurrentKafkaListenerContainerFactory` spins up `concurrency` separate `KafkaMessageListenerContainer` instances, **each wrapping its own full `KafkaConsumer`** — not a shared consumer with a thread pool behind it. That matters because `KafkaConsumer` is not thread-safe; Spring's model sidesteps that by giving each thread its own consumer instance, each independently joining the same group.

Consequences:
- **Concurrency is capped by partition count.** "More listener threads than partitions would just sit idle" — a partition can only be claimed by one consumer.
- **Ordering is preserved per-partition, not per-topic.** Each thread processes its assigned partition's messages strictly in offset order; across partitions there's no ordering guarantee at all (see Q14).
- **If you want more parallelism than partitions allow**, the usual move is handing off each received record to a downstream executor — but then you've decoupled "received" from "processed," so you must manually manage offset commits (Q7) and accept that ordering guarantees end at the point you hand off, unless you re-shard the internal queue by key.
- **A slow message on one partition doesn't block others** — one partition being slow (e.g., a poison message under retry) only stalls that partition, not the whole topic. The `DefaultErrorHandler` + `ExponentialBackOff` + DLT setup exists specifically so a *permanently* bad message doesn't stall its partition forever — after `max-attempts`, it's shipped to `shipment-events.DLT` instead.

### 3. How does consumer rebalancing work?

When group membership or subscriptions change, the group's **coordinator** (a broker) redistributes partition ownership. Mechanically:

1. Each consumer sends periodic **heartbeats** to the coordinator on a background thread.
2. On a trigger (Q5), the coordinator starts a rebalance: all members send `JoinGroup`.
3. The coordinator picks one member as the **group leader** (not the same as a partition leader) and hands it the full member list + subscriptions.
4. The group leader runs the **partition assignor** (`partition.assignment.strategy`) locally and returns the assignment via `SyncGroup`; the coordinator distributes it to everyone.
5. Each consumer resumes fetching from its newly assigned partitions, at the last committed offset.

Two rebalance *protocols* matter:

- **Eager rebalancing** (`RangeAssignor`, `RoundRobinAssignor`): every consumer **revokes all its partitions** before rejoining — a "stop-the-world" pause where *nothing* in the group is being consumed until reassignment completes, even partitions that end up right back with the same owner.
- **Cooperative incremental rebalancing** (`CooperativeStickyAssignor`): consumers keep processing partitions that aren't moving. Only the specific partitions being reassigned are revoked, and it takes (usually) two rebalance rounds rather than a full stop.

### 4. How can consumer rebalancing be triggered programmatically?

- **Stop/close a consumer** (or a Spring listener container via `KafkaListenerEndpointRegistry.getListenerContainer(id).stop()`) — leaving the group triggers a rebalance among the survivors.
- **`KafkaConsumer#enforceRebalance()`** (Kafka 2.4+) — forces the current consumer to trigger a rebalance on its next `poll()`, without leaving the group.
- **Change the subscription** — calling `subscribe()` again with a different topic list/pattern triggers a rebalance.
- **Change partition count** on a subscribed topic (`kafka-topics.sh --alter --partitions N`) — the added partitions need assigning, so the group rebalances.
- **`group.instance.id`** (static membership) is the inverse lever: setting it means a consumer that restarts within `session.timeout.ms` rejoins with its *same* identity and gets its old partitions back without triggering a rebalance at all.

### 5. When does a Kafka consumer group rebalance occur?

- A consumer **joins** the group (new instance started).
- A consumer **leaves** cleanly (graceful shutdown calls `consumer.close()`, sending `LeaveGroup`).
- A consumer is **declared dead**: it misses `session.timeout.ms` worth of heartbeats (crash, GC pause, network partition), or its processing thread fails to call `poll()` again within `max.poll.interval.ms` even though heartbeats (on a separate thread since Kafka 0.10.1+) are still going out.
- The **subscription changes** (pattern-subscribed group picks up a new matching topic).
- **Partition count increases** on a subscribed topic.
- The **group coordinator** itself fails over to a different broker.

### 6. If a consumer crashes while reading messages, what happens?

Nothing is lost, but you can get **duplicates** — Kafka consumer semantics are at-least-once by default. Sequence:

1. The crashed consumer stops heartbeating. Once `session.timeout.ms` elapses (or `max.poll.interval.ms` elapses without a `poll()`), the coordinator evicts it and triggers a rebalance.
2. Its partitions are reassigned to surviving group members.
3. Each new owner resumes from the **last committed offset** for that partition — not from wherever the crashed consumer had actually gotten to in memory.
4. Any message the crashed consumer had *fetched and started processing* but **not yet committed** the offset for gets **redelivered** to the new owner and reprocessed.

This is why notification-service's design (Phase 8) uses manual ack with an idempotency key: "ack only after the notification is actually sent, so a message redelivered after a crash-before-ack doesn't double-send."

### 7. How do you acknowledge messages in Kafka?

There's no per-message ack like JMS — acknowledgement **is offset commit**. Whatever offset a consumer has committed for a partition is where it (or whoever takes over that partition) resumes. Spring Kafka wraps this in `AckMode`:

- **RECORD** — commit after every single record.
- **BATCH** (Spring's default) — commit once after processing all records returned by one `poll()`. This is what order-service/shipping-service's listeners actually run under — neither declares an `Acknowledgment` parameter or a custom `ackMode`.
- **MANUAL / MANUAL_IMMEDIATE** — the listener takes an `Acknowledgment ack` parameter and calls `ack.acknowledge()` explicitly, only once the real side effect has succeeded.
- **COUNT / TIME / COUNT_TIME** — commit every N records / every N ms / whichever comes first.

Underlying Kafka-level knob: `enable.auto.commit` (Spring sets this `false` and manages commits itself via the AckMode above).

### 8. How do two consumer groups consume the same topic?

Consumer groups are **independent** — Kafka doesn't do topic-level "this message was consumed" bookkeeping, only *per-group* offset tracking. If two groups subscribe to the same topic, **each group gets its own complete copy of every message**, each with its own offsets committed under its own `group.id` in `__consumer_offsets`. Within each group, partitions are still divided among that group's instances (Q1). This is the standard pub/sub-over-partitioned-log pattern: fan-out across groups, load-balance within a group.

### 9. Kafka producer acknowledgements: acks=0, 1, all

- **`acks=0`** — fire and forget. Producer doesn't wait for any broker response at all. Fastest, but a message can be silently lost with zero indication to the producer.
- **`acks=1`** — leader-only. Producer waits for the partition **leader** to write to its own log, then returns success — *before* followers have replicated it. If the leader crashes before followers catch up, that acknowledged message is gone.
- **`acks=all`** (a.k.a. `acks=-1`) — producer waits until **all current in-sync replicas** (governed by the topic's `min.insync.replicas`) have written the message, not just the leader.

`acks=all` alone isn't sufficient for safe retries — pair it with `enable.idempotence: true`: without idempotence, a retried send after a timeout could duplicate a message whose ack was simply lost in transit even though the broker-side write succeeded.

### 10. Leader and follower replication — ensuring message durability

Each partition has one **leader** broker (handles all reads/writes for that partition) and N **followers** that passively replicate the leader's log. The **ISR (in-sync replica set)** is the subset of followers (plus the leader) caught up within `replica.lag.time.max.ms`. Durability comes from three settings working together:

- **`replication.factor`** — how many total copies of each partition exist across brokers.
- **`min.insync.replicas`** — how many replicas (including the leader) must have the write before it's considered committed at all.
- **Producer `acks=all`** — the producer must actually *ask* to wait for all in-sync replicas.

This project's cluster (docs/adr/0013) uses `replication.factor=3` / `min.insync.replicas=2`: tolerates one broker being down while still surviving loss of one *further* replica without data loss. Proven concretely by killing a partition's leader broker mid-produce and confirming all 60 messages were still consumable afterward (zero producer errors, transparent leader failover).

### 11. 1 leader + 5 followers — guarantee write reaches leader + at least one follower

Replication factor 6 (1 leader + 5 followers). To guarantee durability at "leader plus at least one follower" specifically:

- Set the topic's **`min.insync.replicas=2`** — the broker won't acknowledge a write as committed until 2 replicas (leader + ≥1 in-sync follower) have it.
- Set the producer's **`acks=all`** — so the producer actually waits for that ISR threshold.

Deliberately weaker than requiring all 6 replicas (`min.insync.replicas=6`, which would mean losing *any single* follower blocks all writes — worse availability for no real benefit). RF=6/ISR=2 tolerates up to 4 simultaneous replica failures before writes stop, while guaranteeing every acknowledged write exists on 2 independent brokers.

### 12. Important @KafkaListener attributes

```java
@KafkaListener(
        topics = "${order.kafka.shipment-events-topic:shipment-events}",
        groupId = "${spring.kafka.consumer.group-id}",
        concurrency = "${order.kafka.shipment-events-listener.concurrency:3}",
        containerFactory = "shipmentEventsListenerContainerFactory"
)
```

- **`topics`** — which topic(s) to subscribe to (also `topicPattern` for regex subscription, or `topicPartitions` for manual partition assignment bypassing group coordination entirely).
- **`groupId`** — which consumer group this listener joins.
- **`concurrency`** — number of listener container threads (Q2).
- **`containerFactory`** — points at a `ConcurrentKafkaListenerContainerFactory` bean where non-default behavior is wired in (error handler, retry/backoff, DLT recoverer).
- Others worth knowing: **`id`** (unique listener id, needed to fetch the container later via `KafkaListenerEndpointRegistry`), **`batch = true`** (method receives `List<ConsumerRecord<K,V>>` instead of one at a time), and adding an `Acknowledgment ack` parameter to the listener method (only functions if the container factory's `ackMode` is `MANUAL`/`MANUAL_IMMEDIATE`).

### 13. Event-driven architecture and Kafka's role in it

EDA decouples services in time and in knowledge-of-each-other: a producer emits a fact without knowing or caring who's listening; consumers react independently. Kafka is the durable, replayable log connecting the two sides — durability is what lets a consumer be down for a while and catch up later without losing anything.

Two EDA styles, both present in this project:

- **Orchestration** — `OrderSagaOrchestrator` explicitly drives each saga step and knows the whole sequence. Centralized control, but coupled to every step.
- **Choreography** — order-service's reaction to `shipment-events` is shipping-service publishing a fact it doesn't know or care who consumes, and order-service reacting on its own terms. No central coordinator dictates the reaction.

The transactional outbox pattern (docs/adr/0015) is what makes the "event" reliable in the first place — without it, "order completed in the DB" and "order-completed event published" are two independent writes that can diverge (the dual-write problem).

### 14. How is ordering maintained in Kafka?

Kafka guarantees ordering **only within a single partition** — never across partitions of a topic, and never across topics. Two mechanisms this project depends on directly:

- **Producer side — partitioning by key.** Every `OutboxEvent`'s `partition_key` is the order's `customerId`, used as the Kafka message key. Kafka's default partitioner routes all messages with the same key to the same partition, so every event for one customer is strictly ordered relative to each other — while different customers' events spread across all partitions for parallelism. `OrderEventPartitioningTest` proves this against the real cluster.
- **Consumer side — one thread per partition.** Because a partition is only ever owned by one consumer thread within a group, that thread processes its partition's records strictly in offset order. Handing a received record off to a separate thread pool for processing breaks that ordering guarantee unless the pool is re-sharded by the same key Kafka partitioned on.

The practical rule: **if two events must be observed in order, they need the same partition key** — topic-wide ordering doesn't exist regardless of `acks` or replication settings.

---

## Part 2 — Kafka: step-by-step learning path

A bottom-up path — each stage builds the mental model the next stage needs, with a hands-on exercise runnable against a real multi-broker cluster.

**Stage 0 — The core abstraction: log, not queue.** A Kafka topic is a durable, append-only, partitioned log — not a queue that empties when read. Messages aren't removed on consumption; consumers track a *position* (offset). Hands-on: produce a few messages, consume `--from-beginning` twice, see the same messages both times — nothing is "consumed away."

**Stage 1 — Partitions and why they exist.** Why one log per topic wouldn't scale, how partitioning spreads a topic across brokers, and that ordering is a per-partition property. Hands-on: `kafka-topics.sh --describe` a topic, look at partition/leader layout.

**Stage 2 — Producers: keys and partitioning.** How the default partitioner assigns a record to a partition (hash of key, or round-robin if key is null); why a key gives ordering guarantees for related events. Hands-on: produce keyed messages, confirm same key → same partition every time; then read `OrderEventPartitioningTest` as the automated version of the same proof.

**Stage 3 — Producer durability: acks and replication.** Leader/follower per partition, ISR, `min.insync.replicas`, then the three `acks` levels. Hands-on: kill a partition's leader broker mid-produce with `docker stop`, watch `--describe` show the new leader and shrunk ISR, consume-from-beginning and count messages (this is exactly what docs/adr/0013 did).

**Stage 4 — Consumers: polling and offset commits.** The poll loop, why Kafka consumers are pull-based, and that committing an offset *is* the acknowledgement. Hands-on: write a raw `KafkaConsumer` that polls and manually `commitSync()`s, kill it mid-stream before a commit, restart it, watch it redeliver the last uncommitted batch.

**Stage 5 — Consumer groups and partition assignment.** `group.id`, one-partition-one-consumer-per-group. Hands-on: run the raw consumer twice with the same `group.id` against a multi-partition topic, watch each instance get a subset of partitions; add a third instance and watch reassignment.

**Stage 6 — Rebalancing mechanics.** Coordinator, JoinGroup/SyncGroup, group leader vs partition leader, eager vs cooperative-sticky assignors, session.timeout vs max.poll.interval eviction. Hands-on: 3 consumer instances in one group, scale one down mid-load, log the reassignment — once with `RangeAssignor` and once with `CooperativeStickyAssignor`, diff the logs to see the stop-the-world pause appear and disappear.

**Stage 7 — Delivery semantics as a deliberate choice.** At-most-once vs at-least-once vs effectively-once (idempotent consumer + at-least-once); Kafka doesn't give exactly-once consumption for free. Hands-on: manual ack, simulate a crash between "processed" and "acked," redeliver, prove no duplicate side-effect via an idempotency key.

**Stage 8 — Spring Kafka's abstraction layer.** `@KafkaListener` attributes, `concurrency`, `AckMode`, `DefaultErrorHandler` + `DeadLetterPublishingRecoverer`. Hands-on: map every line of `OrderShipmentEventListener`/`OrderShipmentKafkaConsumerConfig` back to a Stage 4-7 concept.

**Stage 9 — Event-driven architecture patterns.** Choreography vs orchestration, event notification vs event-carried state transfer, the dual-write problem and why the transactional outbox pattern exists. Hands-on: trace the real saga — `OrderSagaOrchestrator` (orchestration) next to `OrderShipmentEventListener` reacting to `shipment-events` (choreography); re-read docs/adr/0015's rejected-alternatives section for the dual-write problem.

Suggested pacing: Stages 0-4 in one sitting; Stages 5-6 as a half-day lab against a real cluster (the one most people memorize without ever watching happen); Stage 7 as its own focused session; Stages 8-9 last, largely by rereading existing code with the new vocabulary.

---

## Part 3 — Spring Batch: step-by-step learning path

Grounded in `batch-service` (`SettlementJobConfig`, `PriceUpdateJobConfig`, docs/adr/0026, docs/adr/0027).

**Stage 0 — What batch is for, and why it's a different tool than Kafka.** Batch is bounded datasets, processed in scheduled runs, where throughput and restartability matter more than latency — e.g. "aggregate every order since midnight" rather than "react to this one order the instant it completes."

**Stage 1 — The domain model: Job, Step, JobInstance, JobExecution.** A **Job** is the definition; a **JobInstance** is one logical run, identified by its **JobParameters**; a **JobExecution** is one *attempt* at that instance (a failed attempt + a later successful retry are two executions of the same instance); the **JobRepository** persists all of this so it survives a process restart. Hands-on: read `SettlementJobParameters` — `fromDate`/`toDate`/`settlementRun` *are* the JobParameters that give a run its identity; query `BATCH_JOB_INSTANCE`/`BATCH_JOB_EXECUTION` after a run.

**Stage 2 — Chunk-oriented steps: Reader → Processor → Writer.** **ItemReader** produces one item at a time (`JdbcCursorItemReader` streaming a SQL cursor), **ItemProcessor** transforms/filters it, **ItemWriter** batches items up and writes them — and the chunk size is the transaction boundary: read N items, process them, write+commit as one transaction, then read the next chunk. Hands-on: read `settlementStep`'s `.chunk(chunkSize, transactionManager)` wiring (chunk-size: 50); trace what happens to order #26 of 100 if the process dies right after chunk 1 commits.

**Stage 3 — Restart semantics.** No `RunIdIncrementer` is what makes restart possible — an incrementer makes every launch a new `JobInstance`, so a failed run could never be resumed. Hands-on: read docs/adr/0026's reproduced failure (9 orders, chunk size 3, deterministic sentinel on order 5) — first run commits chunk 1's 3 rows and fails; relaunch with identical parameters resumes from chunk 2 in single-digit milliseconds. Run `SettlementJobRestartTest` and watch the row counts change at each stage. Contrast with `PriceUpdateJobConfig`'s opposite choice — a fresh `JobInstance` every launch via a unique `triggeredAt` parameter, safe because its writer is an idempotent upsert.

**Stage 4 — Tasklet steps, and multi-step Jobs.** A **Tasklet** is a single arbitrary unit of work (no reader/processor/writer split); a Job is a directed sequence of Steps that can mix chunk and tasklet types. Hands-on: `SettlementReportTasklet` running after `settlementStep` (`.start(settlementStep).next(settlementReportStep)`), summarizing just-written rows into a text file.

**Stage 5 — `@StepScope` and late-bound job parameters.** A normal `@Bean` is constructed once at startup, but a reader needing `fromDate` from *this specific job's parameters* can't be built until the job launches. `@StepScope` defers bean creation until step execution so `#{jobParameters[...]}`/`#{stepExecutionContext[...]}` SpEL resolves against the actual running execution. Hands-on: read `partitionedSettlementReader` binding `#{stepExecutionContext['minId']}`/`['maxId']` — each partition worker gets its own `@StepScope` instance bound to a different range.

**Stage 6 — Scaling a step: partitioning.** A **Partitioner** splits the input space into N independent ranges; a **PartitionHandler** (`TaskExecutorPartitionHandler`) runs one worker Step per partition concurrently. Hands-on: read `OrderIdRangePartitioner` (partitioning by order-id range, not an invented "region" column, to avoid coupling to order-service's schema); read docs/adr/0027's real benchmark (2062ms single-threaded vs 594ms at gridSize=4, ~3.5x — not exactly 4x due to partitioner overhead, worker startup, uneven remainder). Run `SettlementPartitioningBenchmarkTest` for your own numbers.

**Stage 7 — Datasource wiring: framework metadata vs domain data vs external reads.** Three kinds of data: Spring Batch's own bookkeeping tables (framework-owned), this service's own domain tables (Flyway-migrated), and read access into other services' databases for reporting (a narrow, documented exception to normal service isolation). Hands-on: read `DataSourceConfig` — three `DataSource` beans, only `batchDataSource` marked `@Primary`; `orderSourceDataSource`/`bulkImportSourceDataSource` wired only into readers, never writers. Cross-reference `spring.batch.jdbc.initialize-schema: always` next to `spring.flyway.enabled: true` in the same config file — two different provenance stories for two kinds of tables.

**Stage 8 — Triggering a Job, and the auto-run gotcha.** `JobLauncher.run(job, jobParameters)` is the entry point every trigger path calls. Spring Boot auto-runs every discovered Job on startup unless `spring.batch.job.enabled: false` is set. Hands-on: compare `EndOfDayEventListener` (authoritative `@KafkaListener` trigger) against `SettlementCronFallback` (a real, fully-wired `@Scheduled` cron job, deliberately inert via `cron-trigger-enabled: false`); read docs/adr/0027 for why event-driven is authoritative and cron is a fallback. Note both catch `JobInstanceAlreadyCompleteException`/`JobExecutionAlreadyRunningException` as safe no-ops — Stage 1-3's JobInstance identity already prevents double-processing, unlike an at-least-once Kafka consumer which needs its own dedup mechanism.

**Stage 9 — Proving it, not just configuring it.** The through-line: don't trust a Spring Batch behavior until you've broken it and watched the recovery — seed a real failure at a real row, run both job variants against identical data for a partitioning claim, produce a real event to a real topic and check the resulting DB rows via a real endpoint.

Suggested pacing: Stages 0-2 in one sitting; Stage 3 deserves its own focus (rerun the restart test, watch counts change); Stages 4-5 together; Stage 6 as a hands-on lab (rerun the benchmark, then try different grid sizes); Stages 7-9 last, mostly rereading existing code with the new vocabulary.
