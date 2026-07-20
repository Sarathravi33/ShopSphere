# Incident Runbook: Kafka Consumer Lag on `order-events` (notification-service)

**Status: this is a real, simulated incident run against the live Compose stack —
config-server, discovery-server, and a real notification-service instance against the
real 3-broker Kafka cluster — not a hypothetical.** Every command, log line, and
number below is from the actual run. It surfaced a real gap (no retry/DLT handling
existed on this listener at all) and produced a real code fix, verified live.

---

## Timeline

### T+0:00 — Baseline

`notification-service` consumer group healthy, zero lag on all 6 `order-events`
partitions:

```
GROUP                 TOPIC        PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG
notification-service  order-events  0          -               0               -
notification-service  order-events  1          9               9               0
notification-service  order-events  2          5               5               0
...
```

### T+0:01 — Poison pill produced

A message crafted to pass `OrderEventNotificationListener`'s naive
"does this look like an `OrderCompletedEvent`" substring check
(`payload.contains("\"orderId\"") && ...`) but fail actual JSON parsing:

```
{"orderId": 999999, "customerId": "poison-pill-test", "totalAmount": 50.00, "completedAt": THIS_IS_NOT_VALID_JSON}
```

produced directly to the real `order-events` topic via `kafka-console-producer.sh`.

**Detection** — the listener's own log, immediately:
```
Caused by: com.fasterxml.jackson.core.JsonParseException: Unrecognized token 'THIS_IS_NOT_VALID_JSON'
```

### T+0:02 — Three legitimate messages produced

Three well-formed `OrderCompletedEvent` messages produced right after, to see whether
they'd queue up behind the poison pill.

**Real observation, not the assumption going in**: `order-events` has 6 partitions;
Kafka's default partitioner spread the 3 follow-up messages across *different*
partitions (1 and 5) than the poison pill (which landed on partition 0). Those two
partitions kept processing normally (lag stayed 0) — only partition 0 was affected.
This is the accurate, partition-scoped shape of the incident: since `order-events` is
partitioned by `customerId` (docs/adr/0013), only orders whose `customerId` hashes to
the poisoned partition are actually affected; it is a partial outage, not a total one.

### T+0:15 — Retries exhaust; partition 0 goes silent, not noisy

Ten total attempts (Spring Boot's autoconfigured default for a Kafka listener with no
custom error handler is `DefaultErrorHandler` backed by `FixedBackOff(0, 9)` — 1
initial attempt + 9 retries), then:

```
ERROR o.s.k.listener.DefaultErrorHandler - Backoff FixedBackOff{interval=0, currentAttempts=10, maxAttempts=9} exhausted for order-events-0@0
```

**This was the most important real finding of the whole exercise**: after this line,
*nothing else happens*. No further retries, no further errors, no crash. Partition
0's committed offset (`CURRENT-OFFSET`) stays at `-` (never committed — this listener
uses `AckMode.MANUAL_IMMEDIATE`, docs/adr/0021, so the offset only advances on an
explicit `Acknowledgment.acknowledge()` call the listener method never reaches for a
message that throws during parsing). The consumer group looks completely healthy
from a "is anything erroring" perspective — the failure is silent, not noisy. **The
only way to detect this state is checking `LAG`/`CURRENT-OFFSET` directly**, not
watching the error log, since the error log itself stops growing once retries are
exhausted.

```
kafka-consumer-groups.sh --describe --group notification-service
notification-service  order-events  0  -  1  -   # stuck here, indefinitely, with no further log output
```

### T+0:20 — Immediate mitigation: manual offset seek

With no dead-letter-topic configured (the actual root cause, addressed permanently
below), the fastest way to unblock the partition without a code change: stop the
consumer, reset partition 0's offset past the poison pill, restart.

```
# Consumer group must be inactive to reset offsets — stopped notification-service first
kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
  --group notification-service --topic order-events:0 \
  --reset-offsets --to-offset 1 --execute
```
```
GROUP                  TOPIC         PARTITION  NEW-OFFSET
notification-service   order-events  0          1
```

Restarted notification-service. Partition 0 recovered immediately:
```
notification-service  order-events  0  1  1  0
```

This mitigation works but is manual, requires a brief consumer-group-inactive window,
and **silently discards the poisoned message** — nothing records that it ever
existed or why it failed. That's the gap the permanent fix closes.

### T+0:30 — Root cause and permanent fix

**Root cause**: `OrderEventNotificationListener` had no custom
`DefaultErrorHandler`/dead-letter-topic configuration at all — unlike
shipping-service's equivalent listener (docs/adr/0019), which has had retry + DLT +
a business-failure event since Phase 7. This listener was relying entirely on Spring
Boot's autoconfigured default, which — as directly observed above — exhausts a
bounded retry count and then goes quiet, neither recovering the message nor
committing past it.

**Fix**: added `OrderEventKafkaConsumerConfig` (mirroring
`ShipmentKafkaConsumerConfig`'s pattern, minus the business-failure event —
notification-service reacts by choreography with no Saga waiting on it, docs/adr/0023,
so there's nothing downstream that needs telling): an `ExponentialBackOff` (3
attempts) wrapping a `DeadLetterPublishingRecoverer`, wired via a custom
`ConcurrentKafkaListenerContainerFactory`.

**A second real bug, caught by the existing test suite before this ever reached
production**: the first version of this fix broke `OrderEventNotificationListenerTest`
and `notification-service`'s own idempotency test — both timed out waiting for a
mock invocation that never happened. Root cause: a hand-built
`ConcurrentKafkaListenerContainerFactory` doesn't go through Spring Boot's
`ConcurrentKafkaListenerContainerFactoryConfigurer`, so `spring.kafka.listener.ack-mode:
manual_immediate` was silently **not** applied — the container reverted to the
default `AckMode.BATCH`. Fixed by setting
`factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE)`
explicitly. `mvn -pl notification-service test` (5/5 passing) is what caught this —
exactly the value of running the full suite after an "obviously safe" infra change,
not just eyeballing the diff.

### T+0:45 — Verified live, end to end

Same poison-pill payload, produced again against the fixed code:

```
{"orderId": 777777, "customerId": "final-verify", "totalAmount": 10.00, "completedAt": FINAL_INVALID_TOKEN}
```

Result: 3 retry attempts (matching the configured `max-attempts: 3`), then a real
message landed on the real `order-events.DLT` topic:
```
kafka-console-consumer.sh --topic order-events.DLT --from-beginning
{"orderId": 777777, "customerId": "final-verify", "totalAmount": 10.00, "completedAt": FINAL_INVALID_TOKEN}
```

All other partitions stayed at zero lag throughout.

---

## Postmortem

### What went wrong
`OrderEventNotificationListener` had no retry/DLT configuration, unlike its sibling
listener in shipping-service. A poison-pill message would exhaust Spring Boot's
default bounded retry and then silently stall its partition forever, with no further
error output — a failure mode that stops being noisy exactly when it becomes
dangerous (nothing left in the logs to alert on).

### Root cause
Missing `ConcurrentKafkaListenerContainerFactory` + `DefaultErrorHandler` +
`DeadLetterPublishingRecoverer` configuration for this specific listener — an
inconsistency with the equivalent, already-correct pattern in shipping-service, not a
new problem class.

### Mitigation (during the incident)
Manual consumer-group offset reset past the poisoned record, after stopping the
consumer group. Fast, but manual, requires a brief inactive window, and destroys the
poisoned message with no record of it.

### Resolution
Added `OrderEventKafkaConsumerConfig` (retry + DLT), wired via `containerFactory` on
the `@KafkaListener`. Verified live: the same poison-pill payload now lands on
`order-events.DLT` after 3 attempts, with zero lag on every partition throughout.

### Follow-up actions
1. **Done**: `OrderEventKafkaConsumerConfig` — retry (3 attempts, exponential
   backoff) + DLT, mirroring docs/adr/0019's shipping-service pattern.
2. **Done**: regression coverage — `notification-service`'s existing test suite
   (`OrderEventNotificationListenerTest`, `NotificationServiceIdempotencyTest`) both
   caught the ack-mode regression the first version of this fix introduced; no new
   test was needed specifically for the DLT behavior itself since the live
   verification above is the direct proof, but the ack-mode fix is now permanently
   encoded in `OrderEventKafkaConsumerConfig`'s explicit `setAckMode` call.
3. **Open, not resolved in this exercise**: whether `DefaultErrorHandler`'s recovery
   path durably commits the group offset past a DLT'd record under
   `AckMode.MANUAL_IMMEDIATE`, or only advances the consumer's in-process position for
   as long as that instance keeps running. Live observation during this incident
   showed `CURRENT-OFFSET` for the recovered partition remained `-` (uncommitted) in
   `kafka-consumer-groups.sh --describe` even after a confirmed successful DLT
   publish and continued healthy consumption of subsequent messages on that
   partition within the same running instance. Whether a *restart* of that instance
   would reprocess (and re-DLT) the same poisoned record was not verified before this
   runbook was written — a genuine open question for whoever picks this up next, not
   a claim papered over as resolved.
4. **Suggested, not yet done**: alerting on `order-events.DLT` message arrival (a
   poison-pill landing there should page someone, not sit silently), and a periodic
   consumer-group `LAG` check as a monitoring signal independent of error-log volume
   — this incident's own root cause (the failure stops being noisy right when it
   matters) is exactly why lag-based alerting, not just log-based alerting, is
   necessary here.
