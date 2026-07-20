# 0021. Manual ack + Redis-backed idempotency for order-completion notifications

## Context
`OrderEventNotificationListener` consumes `order-events` and sends a customer-facing
"your order is complete" notification. Two failure modes have to be handled correctly:
1. If the process crashes **after** sending the notification but **before** the offset
   commits, Kafka will redeliver the same message to whichever consumer picks up that
   partition next — the customer must not receive a duplicate notification.
2. If the process crashes **before** sending, the message must still be redelivered and
   processed — nothing should be silently dropped just because the first attempt died.

Auto-commit (the Spring Kafka default) commits offsets on a timer independent of
whether the listener method actually finished successfully, which is exactly wrong
here: it can commit an offset for a message whose send never completed, permanently
losing that notification.

## Decision — `AckMode.MANUAL_IMMEDIATE`
`spring.kafka.listener.ack-mode: manual_immediate` (config-server:
`notification-service.yml`). `OrderEventNotificationListener.onOrderEvent` takes an
`Acknowledgment` parameter and calls `.acknowledge()` only after
`NotificationService.notifyOrderCompleted` returns — i.e., only after the send has
genuinely happened (or been correctly skipped as an already-processed duplicate). A
crash between send and ack leaves the offset uncommitted, guaranteeing redelivery —
which is exactly why idempotency (below) is required, not optional.

## Decision — Redis `SETNX`-style atomic claim for idempotency
`NotificationIdempotencyStore.markSentIfAbsent(orderId)` calls
`StringRedisTemplate.opsForValue().setIfAbsent(key, "1", ttl)` — Redis's atomic
"set only if absent" primitive. The **first** caller to claim a given `orderId` gets
`true` and proceeds to send; every subsequent claim (a genuine redelivery, or two
concurrent listener threads racing on the same message under some pathological
rebalance timing) gets `false` and skips the send entirely.

**Why Redis over an in-memory `Set`**: an in-memory set is wiped out by the exact
failure mode this exists to guard against — a process crash. Redis survives a real
process restart, so a crash-then-redeliver sequence is still caught correctly by a
**newly started** instance that has no in-memory history of what the dead instance
already sent. This reuses cart-service's existing Redis infrastructure pattern
(`CartRedisStore`) rather than introducing a new datastore for a single boolean flag.
A TTL (`notification.idempotency.ttl`, default `P1D`) bounds the key's lifetime —
long enough to outlast any realistic redelivery window, not kept forever.

`NotificationServiceIdempotencyTest.redeliveredEventDoesNotSendTwice` proves this
directly: calling `notifyOrderCompleted` twice with the identical event returns
`true` then `false`, and `NotificationSenderClient.send` is verified called exactly
once — simulating Kafka's redelivery-after-uncommitted-offset scenario without
needing to actually crash a consumer process.

## Decision — splitting "notify order completed" into two independent channels
The phase's own concept checklist asks for both "manual ack, only after actually
sent" (implying the ack must wait on a synchronous, confirmed send) **and** "`@Async`
fire-and-forget" for the order-confirmation notification — which look contradictory
for the same send. Resolved by treating them as two genuinely different
notifications with different guarantees, both triggered from the same listener call:

- `notifyOrderCompleted` — the customer-facing send. **Synchronous**, idempotent,
  and gates the ack: the whole point of manual ack is that it waits for this.
- `notifyOpsChannelAsync` — a best-effort internal "ops channel" ping. **`@Async`**,
  fire-and-forget, runs on Spring's default `SimpleAsyncTaskExecutor` (deliberately
  the plain default here, in contrast with docs/adr/0022's deliberately-configured
  virtual-thread executor for the marketing-blast case — this exercises the "just use
  `@Async`, no executor tuning needed" end of the spectrum). It is **not** part of the
  idempotency/ack-gating guarantee — a duplicate ops ping is a non-issue, unlike a
  duplicate customer email.

## Consequences
- A notification that's genuinely sent but crashes before the ack commits is
  guaranteed to be re-attempted (not lost) and guaranteed not to duplicate (Redis
  claim already exists) — both halves of the Phase 8 exercise are real, not just one.
- The idempotency guarantee's blast radius is exactly `orderId` — if a future event
  type needs per-notification (not per-order) idempotency, the key scheme needs
  extending; not needed yet since this listener only handles one event shape.
- `SentNotificationLog` (Redis LIST, bounded to 50 entries, `GET
  /api/notifications/recent`) is explicitly **not** part of this guarantee — it's a
  best-effort introspection view, and its own entries could theoretically be lost
  independently of whether the idempotency claim succeeded.

## Alternatives rejected
- **In-memory `ConcurrentHashMap`/`Set` for the idempotency check**: rejected — wiped
  out by the exact crash this exists to survive; would pass a happy-path test while
  failing the real scenario it's meant to prevent.
- **Rely on Kafka's own exactly-once semantics (transactional producer/consumer)
  instead of an application-level idempotency store**: rejected as out of scope —
  EOS solves duplicate *processing* internally to Kafka, but the external side effect
  here (an email actually being sent to a real provider) is outside Kafka's
  transaction boundary entirely; EOS wouldn't prevent a duplicate provider call any
  more than auto-commit would.
- **`AckMode.RECORD` (auto-ack per record after listener return) instead of
  `MANUAL_IMMEDIATE`**: rejected — `RECORD` still commits regardless of whether the
  method threw partway through in a way that left the send in an ambiguous state;
  explicit manual acknowledgment makes "did the send actually happen" the sole
  condition for committing, not "did the method return."
