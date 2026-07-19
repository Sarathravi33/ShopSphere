# 0013. Kafka: 3-broker KRaft cluster, replication.factor=3, min.insync.replicas=2

## Context
This was the one piece of Phase 0 deliberately deferred — Docker wasn't available yet
when Phase 0 was originally built. Docker is now working (see the WSL2 fix in `README.md`
§3), and order-service (Phase 5) is the first service that actually needs Kafka, so this
closes out that leftover task before Phase 5's own work begins.

## Decision
A 3-broker Kafka cluster in KRaft mode (no ZooKeeper), each broker combining the
broker and controller roles, run via `docker-compose.yml` using the official
`apache/kafka:3.7.0` image. `order-events` is created with `--partitions 6
--replication-factor 3 --config min.insync.replicas=2`.

## Why `replication.factor=3` / `min.insync.replicas=2`, not 1 or something stronger
- **Not 1**: a replication factor of 1 means exactly one broker holds each partition —
  losing that one broker loses the data outright, and there's no leader to fail over
  to. The entire point of a multi-broker cluster is defeated by RF=1.
- **`min.insync.replicas=2` with RF=3, not 3**: requiring all 3 replicas in sync before
  acknowledging a write (`min.insync.replicas=3`) means losing *any single* broker
  stops all writes to that partition until it recovers — availability under a single
  failure would be *worse* than with RF=1. RF=3/ISR=2 tolerates one broker being down
  (as proven below) while still surviving the loss of one *further* replica without
  data loss (two copies of every acknowledged write always exist).

## Proven, not just configured
A dedicated single-partition topic (`leader-election-test`, since deleted; not
`order-events` itself, to avoid polluting the real topic with test messages) was used
to reproduce the actual failure, not just assert the config is "correct":

1. A producer (`acks=all`) sent 60 messages, one every 200ms, from a container other
   than the one about to be killed (killing the producer's own process would prove
   nothing about the cluster).
2. Partition 0's leader (broker 3) was killed with `docker stop` 3 seconds into the run
   — mid-stream, with in-flight messages.
3. **Zero producer errors.** The client transparently discovered the new leader and
   retried against it — nothing surfaced to the application.
4. `kafka-topics.sh --describe` immediately after showed the partition failed over:
   `Leader: 1` (was 3), `Isr: [1,2]` (3 correctly dropped once it was unreachable).
5. **A full consume-from-beginning afterward found all 60 messages, `msg-1` through
   `msg-60`, none missing.** Not "the topic looked fine" — the exact count was checked.
6. The killed broker was restarted; `kafka-metadata-quorum.sh describe --status` showed
   all 3 nodes back as voters within a few seconds.

This is the concrete answer to the plan's senior-assessment question for this piece:
*does killing one broker keep the cluster serving, with no data loss* — yes, measured,
not assumed.

## Consequences
- `order-events` (6 partitions, so multiple partition leaders are spread across all 3
  brokers rather than concentrated on one) can absorb a single broker failure with zero
  message loss and no manual intervention, which is exactly the property
  order-service's transactional outbox (Phase 5) depends on for "publish survives a
  broker restart."
- Every producer that cares about this durability must actually configure `acks=all`
  itself — the topic-level `min.insync.replicas` only rejects the write when there
  aren't enough in-sync replicas; the *producer* still has to ask to wait for
  acknowledgement from all in-sync replicas via `acks=all`, or it can silently succeed
  writing to a leader that hasn't yet replicated. Order-service's producer config
  (`acks=all`, `enable.idempotence=true`) is where this actually gets used.
- Local dev cost: 3 JVMs instead of 1. Accepted — the whole point of this exercise is
  observing real multi-broker behavior, which a single-broker "cluster" can't provide
  at all.
- No persistent volumes for the Kafka containers — `docker compose down` loses topic
  data. Acceptable for local dev/learning; noted directly in `docker-compose.yml`.

## Alternatives rejected
- **ZooKeeper-based Kafka**: rejected — KRaft is what a new Kafka deployment would
  actually use today; ZooKeeper mode is legacy and being phased out by the Kafka
  project itself.
- **`bitnami/kafka` image**: tried first, the specific tag used no longer resolves on
  Docker Hub (Bitnami's free-tier image availability has been in flux); switched to the
  official `apache/kafka:3.7.0` image, which pulled and worked without issue.
- **Single-broker "cluster" for simplicity**: rejected — it cannot demonstrate
  replication or leader election at all, which is the specific concept this phase
  exists to land.
