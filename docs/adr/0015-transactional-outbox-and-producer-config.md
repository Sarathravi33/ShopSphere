# 0015. Transactional outbox for order-completed events, with a durable Kafka producer

## Context
Once an order completes, other consumers eventually need to know — but publishing a
Kafka message and committing the order's own database write are two different
resources. Doing them naively (write to Postgres, then separately call
`kafkaTemplate.send`) is a dual-write: either can succeed while the other fails, and
there is no way to make both atomic across a relational database and a Kafka broker.

## Decision
`OrderService.completeOrder` writes the `Order` status change (`COMPLETED`) and a new
`OutboxEvent` row in the **same local Postgres transaction**. There is never a moment
where the order is `COMPLETED` in the database but no record exists that an
"order completed" event needs publishing, or vice versa — the transaction either
commits both or neither. `OutboxPoller.publishPendingEvents`, on its own
`@Scheduled` cadence (`order.outbox.poll-interval-ms`, default 1000ms), separately
queries `outbox_event WHERE processed_at IS NULL` and publishes each to Kafka, marking
it processed only after the send genuinely succeeds (`.get()` on the send future). A
publish failure leaves the row unprocessed for the next poll — delayed delivery, never
lost.

## Producer durability configuration
`spring.kafka.producer` (config-server's `order-service.yml`): `acks: all`,
`enable.idempotence: true`, `retries: 5`, `retry.backoff.ms: 500`,
`max.in.flight.requests.per.connection: 5`. `acks=all` requires every in-sync replica
to acknowledge before the send is considered successful — paired with the topic's
`min.insync.replicas=2` (docs/adr/0013), a write only succeeds once it's durable on at
least 2 of the 3 brokers. Idempotence is what makes the 5 retries safe: without it, a
retried send after a transient timeout could duplicate a message if the original
actually succeeded server-side but the ack was lost in transit before this producer
saw it.

## Partitioning by customerId
Every `OutboxEvent`'s `partition_key` is the order's `customerId`, used as the Kafka
message key. Keying by customer means every event for one customer lands on the same
partition — Kafka only guarantees ordering within a partition, so this is what
preserves per-customer event ordering downstream, without needing a single-partition
topic (which would remove all parallelism). `OrderEventPartitioningTest` proves this
against the real 3-broker, 6-partition cluster: 4 customers' worth of keyed events,
interleaved, every one lands on exactly one partition per customer.

## Why the poller runs on a schedule, not inline in the request
Publishing inline (inside the same request that completes the order) would mean a slow
or unavailable Kafka broker directly extends checkout latency, and a broker outage
would fail checkouts entirely even though the order itself completed correctly in
Postgres. Decoupling publish from the request means Kafka's availability is not on the
checkout critical path — at the cost of eventual (not immediate) delivery, bounded by
the poll interval.

## Consequences
- No dual-write: the order-completed event is exactly as durable as the order row
  that describes it.
- Event delivery is eventually consistent, not immediate — up to `poll-interval-ms`
  of delay, more under a Kafka outage (the row simply stays unprocessed).
- The `outbox_event` table grows with every completed order; nothing here prunes
  processed rows. A production system would need a cleanup job (e.g., delete rows
  processed more than N days ago) — out of scope for this exercise.
- `OutboxPoller` currently has no dead-letter handling for a row that fails
  indefinitely (e.g., a permanently malformed payload) — it would retry forever on
  every poll. Acceptable here since the payload is generated internally and can't
  actually be malformed; a production system ingesting external data would need a
  retry-count cap and a dead-letter path.

## Alternatives rejected
- **Dual-write (save order, then send to Kafka directly)**: rejected — exactly the
  non-atomicity problem this pattern exists to avoid.
- **Change Data Capture (e.g., Debezium reading Postgres's WAL)**: a more
  infrastructure-heavy way to get the same guarantee without a poller or an
  `outbox_event` table at all. Rejected for this exercise as disproportionate
  operational complexity for one event type; a real production system with many
  aggregates emitting many event types might well prefer it.
- **`acks=1` (leader-only ack)**: rejected — durable only if the leader never fails
  before replicating; docs/adr/0013's kill-broker exercise specifically demonstrated
  why relying on a single broker's ack isn't enough.
