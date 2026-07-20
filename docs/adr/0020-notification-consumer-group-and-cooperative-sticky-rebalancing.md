# 0020. notification-service consumer group sizing and cooperative-sticky rebalancing

## Context
Phase 8's concept checklist asks for real, hands-on exposure to consumer-group
mechanics: consumer groups, partition assignment, and rebalancing on membership
change — not just a `@KafkaListener` annotation that happens to work. `order-events`
(docs/adr/0013) has 6 partitions, replication factor 3. notification-service consumes
it as an independent, horizontally-scalable consumer group, and this ADR documents
what was actually observed running 3 real JVM instances against it, including a
genuine misconfiguration hit along the way.

## Decision — `CooperativeStickyAssignor`
`spring.kafka.consumer.properties.partition.assignment.strategy` is set to
`org.apache.kafka.clients.consumer.CooperativeStickyAssignor` (config-server:
`notification-service.yml`), instead of the default eager range/round-robin
assignors. Under eager assignment, every rebalance revokes **all** partitions from
**all** group members before reassigning — a stop-the-world pause across the whole
group even when only one member joined or left. Cooperative-sticky instead only moves
the specific partitions that must move, letting unaffected members keep consuming
uninterrupted during a rebalance.

## Decision — manual ack, `AckMode.MANUAL_IMMEDIATE`
Paired with docs/adr/0021's idempotency store: offsets only commit when
`Acknowledgment.acknowledge()` is called after a genuine send, not automatically on
poll return.

## A genuine concurrency-sizing mistake, caught during live verification
The first live-verification pass ran 3 instances each with
`notification.kafka.listener.concurrency=6` — matching `order-events`' partition
count, the same reasoning applied to every other service in this project (concurrency
= partition count, so no listener thread sits idle). That reasoning is correct **for a
single instance**, but wrong once more than one instance shares the group: 3 instances
× 6 threads = 18 competing consumer objects for only 6 partitions. Inspecting
`kafka-consumer-groups.sh --describe` showed all 6 partitions assigned to
consumer-ids `consumer-notification-service-1` through `-6` — which looked like a
single instance had claimed everything, until cross-checking against each instance's
own log (`partitions assigned:` lines) confirmed it directly: **instance 1** (the
first to start) held all 6 partitions; instances 2 and 3 had zero non-empty
assignments anywhere in their logs, across three separate rebalance generations, even
though both had fully and successfully joined the group with the `cooperative-sticky`
protocol.

This is not a bug — it's the correct, fair outcome of the actual configuration. With
18 total group members and only 6 partitions, a balanced assignment gives at most 1
partition to 6 of the 18 members and 0 to the rest; which 6 happen to be first-started
instance 1's threads is exactly what cooperative-sticky's "prefer to keep existing
assignments" rule predicts. **The fix is sizing `concurrency` to the number of
instances you expect to run, not the raw partition count**: `partitions ÷ expected
instance count`. Reconfigured to `concurrency=2` per instance (6 partitions ÷ 3
instances), all further verification below used this corrected value.

## Real observed rebalance evidence (3 instances, `concurrency=2`)
**Steady state**, confirmed by correlating each instance's own Kafka client `memberId`
(logged on join) against `kafka-consumer-groups.sh --describe`'s output — the
describe output's `CLIENT-ID` column (e.g. `consumer-notification-service-1`) is
**not** globally unique across instances, since each JVM independently numbers its own
listener threads starting from 1; only the full `memberId` (client-id + broker-assigned
UUID) distinguishes them:

| Instance | Partitions held |
|---|---|
| 1 (port 8089) | `order-events-0`, `order-events-1` |
| 2 (port 18089) | `order-events-4`, `order-events-5` |
| 3 (port 18090) | `order-events-2`, `order-events-3` |

**Instance 1 was then killed** (`taskkill /F` on its PID — a hard process kill, no
graceful consumer `close()`). The broker did not notice immediately: generation stayed
at 9 for several minutes after the kill (detection is bounded by the consumer
`session.timeout.ms`/heartbeat mechanism, not instantaneous). Once the missed
heartbeats were detected, generation advanced to 10 and both survivors logged a real
incremental rebalance:

- Instance 2's own log: `Successfully joined group with generation
  Generation{generationId=10, ..., protocol='cooperative-sticky'}`, followed by
  `partitions assigned: [order-events-0]` — picking up instance 1's first orphaned
  partition, while keeping its own existing `order-events-4`/`-5` (no revoke logged
  for them — cooperative-sticky's core property: unaffected assignments aren't
  touched).
- Instance 3's own log: same generation-10 join, `partitions assigned:
  [order-events-1]` — picking up instance 1's other orphaned partition, keeping its
  existing `order-events-2`/`-3`.
- Both resumed from the last **committed** offset for the newly-acquired partition
  (logged: `Setting offset for partition order-events-1 to the committed offset
  FetchPosition{offset=9, ...}`) — no re-processing of already-acked messages, no gap.

**Final state**: instance 2 owns `{0, 4, 5}`, instance 3 owns `{2, 1, 3}` — 3
partitions each, an even split of all 6 across the 2 survivors, with zero downtime for
the partitions that didn't need to move.

## Consequences
- `notification.kafka.listener.concurrency` defaults to `6` in
  `config-server/config-repo/notification-service.yml` — correct for a single-instance
  dev run, but must be tuned down (e.g. `--notification.kafka.listener.concurrency=2`)
  before running more than one instance, or most consumer threads across the fleet
  will sit permanently idle. This is now documented inline in the config file.
- Rebalance-on-death is not instantaneous; it's bounded by Kafka's consumer session
  timeout, not the moment the process actually dies. A production deployment that
  needs faster failover should tune `session.timeout.ms`/`heartbeat.interval.ms`
  deliberately, trading faster detection against a higher risk of false-positive
  rebalances under transient GC pauses.
- The `describe` CLI's `CLIENT-ID` column is not a reliable way to identify which
  physical instance owns a partition when multiple instances share a group — only the
  full `memberId` (or each instance's own log) can.

## Alternatives rejected
- **Eager (range/round-robin) assignor**: rejected — every membership change would
  revoke and reassign all 6 partitions across all instances, pausing consumption
  fleet-wide for a rebalance that, as shown above, only actually needs to move 1-2
  partitions.
- **Leave `concurrency=6` and treat idle threads as harmless**: rejected once actually
  observed — beyond wasting thread resources, it defeats the purpose of the live
  rebalance exercise (with all partitions parked on one instance, killing a
  *different* instance than the one holding everything would show no rebalance at
  all, which is a worse teaching outcome).
