# 0019. Shipment as an async Saga step; @KafkaListener retry/DLT + business-failure event

## Context
Every prior Saga step (pricing, inventory, payment) is a synchronous REST call the
orchestrator waits on before proceeding. Phase 7's concept checklist explicitly asks
for shipment creation to be driven by a `@KafkaListener` with real retry/backoff/
dead-letter-topic configuration — which means shipment creation cannot be a
synchronous call at all; it has to be genuinely asynchronous, with shipping-service
consuming a request event and order-service reacting to whatever it eventually
publishes back.

## Decision — the async step
`OrderSagaOrchestrator.checkout` now stops at `PAYMENT_CHARGED`: after charging
payment, it writes a `SHIPMENT_REQUESTED` outbox row (same atomic
outbox-in-the-same-transaction pattern as every other step, docs/adr/0015) to a new
`shipment-requests` topic, and returns. The HTTP response reflects `PAYMENT_CHARGED`,
not completion — a real e-commerce checkout API shape: the client gets an
acknowledgement, not a synchronous guarantee that a physical shipment now exists.

shipping-service's `ShipmentRequestListener` consumes `shipment-requests`, creates a
`Shipment` row, and publishes a `SHIPMENT_CREATED` (or, on exhausted retries,
`SHIPMENT_FAILED`) event to a second topic, `shipment-events` — using its own
transactional outbox (`ShipmentOutboxEvent`/`ShipmentOutboxPoller`), the same pattern,
for the same dual-write reason.

order-service's new `OrderShipmentEventListener` consumes `shipment-events` and reacts
via two new `OrderSagaOrchestrator` methods:
- `completeAfterShipmentCreated`: transitions `SHIPMENT_CREATED` → `COMPLETED`, writes
  the `ORDER_COMPLETED` outbox event, enqueues fulfillment dispatch — everything
  `checkout` used to do synchronously in Phase 5, now triggered by the async
  callback instead.
- `compensateAfterShipmentFailure`: releases every reserved line item's inventory (in
  reverse order, reusing the same compensation logic as the synchronous failure paths)
  **and refunds the payment** — new in Phase 7, since by the time shipment can fail,
  payment has already fully succeeded, unlike every earlier compensation path where
  payment was never charged in the first place.

## Why orchestration for pricing/inventory/payment but choreography for shipment
This is the split docs/adr/0014 anticipated: steps that must complete before the
caller can be told anything meaningful (a charge either succeeded or it didn't, right
now) stay synchronous and orchestrator-driven; a step whose real-world completion time
is inherently unbounded and asynchronous (a carrier booking) is modeled as an event,
not a blocking call. Forcing shipment into the synchronous path would mean either the
HTTP response hangs on an external system's latency, or a fake synchronous wrapper
that doesn't reflect the real integration shape.

## Why refund is a plain method, not another CircuitBreaker/Bulkhead showcase
payment-service's `/api/payments/refund` reuses `PaymentStatus.REFUNDED` and the same
service, with no new resilience annotations. The CircuitBreaker/Bulkhead concept was
already fully exercised in Phase 6 (docs/adr/0018) against the gateway *charge* call
specifically; refund is a straightforward internal state transition, and adding
resilience wrapping here would be decoration, not a new concept being learned.

## Decision — retry, dead-letter-topic, and a distinct business-failure event
Both listeners (`ShipmentRequestListener` in shipping-service,
`OrderShipmentEventListener` in order-service) use a `DefaultErrorHandler` with an
`ExponentialBackOff` and a `ConsumerRecordRecoverer`, wired via an explicit
`ConcurrentKafkaListenerContainerFactory` bean (not the autoconfigured default) so the
retry/DLT policy is one reviewable place, not scattered annotation attributes.
`concurrency` is set to match each topic's partition count (3) — more listener threads
than partitions would just sit idle.

shipping-service's recoverer does two distinct things once retries are exhausted:
1. Delegates to a real `DeadLetterPublishingRecoverer`, publishing the poison message
   to `shipment-requests.DLT` — ops-level recovery: an operator can inspect and
   potentially replay it.
2. **Separately** calls `ShipmentService.recordFailure`, writing a `SHIPMENT_FAILED`
   outbox event to `shipment-events` — the business-level signal that actually drives
   order-service's compensation.

These are not the same thing, and conflating them would be a real bug: a DLT publish
is invisible to any other service unless something explicitly consumes the DLT topic.
Without the separate business event, order-service would never learn a shipment
request failed — the order would sit at `PAYMENT_CHARGED` forever, charged but never
fulfilled or refunded. `ShipmentRequestListenerTest` proves both halves independently:
the poison message lands on `shipment-requests.DLT` **and** a `SHIPMENT_FAILED` event
appears on `shipment-events`.

order-service's own listener has a matching but simpler error handler: a failure
processing a `shipment-events` message (a bug in the listener itself, not a business
outcome) has no further saga step to notify, so landing on `shipment-events.DLT` for
manual investigation is sufficient — no second event needed.

## A genuine Resilience4j surprise, hit while testing this (Phase 6 continued)
Not new to this phase, but directly relevant to why `ShipmentRequestListenerTest`
checks both the DLT and the business event rather than assuming one implies the
other: Resilience4j's `@Bulkhead(type = THREADPOOL)` (docs/adr/0018) never throws
synchronously on rejection — the same "the failure signal doesn't automatically reach
where you'd expect" class of bug this ADR's dual-signal design exists to prevent.

## A genuine Kafka-testing gotcha, hit while writing `OrderShipmentEventListenerTest`
The first draft pointed the test straight at the real `shipment-events` topic. Two
distinct problems showed up, only under the *full test suite* (never in isolation):
1. **Cross-context consumer-group collision.** Several order-service test classes
   share a Spring context cache key (identical `@MockBean` sets) and therefore a
   single, fixed `spring.kafka.consumer.group-id` from test config. A *different*
   test class's context — with an **unmocked**, real `PaymentClient` — was, in one
   run, the group member Kafka happened to assign the test's message to, so the real
   client attempted (and failed) a network call while the test's own mock recorded
   nothing.
2. Even after giving this test its own unique consumer group,
   `auto-offset-reset: latest` on a **brand-new** group raced the consumer's initial
   join against the test's own `send()` — a message produced before the consumer
   finished joining the group is gone for that group, permanently, under `latest`.

The fix that actually worked: a throwaway `shipment-events-test-*` topic — created and
deleted in `@BeforeAll`/`@AfterAll`, the same convention `OrderEventPartitioningTest`
already established — with `order.kafka.shipment-events-topic` overridden via
`@DynamicPropertySource` to point the listener at it. A dedicated, empty-at-start
topic sidesteps both problems at once: no other context's consumer group is remotely
plausible competition for it, and `earliest` on a topic with no pre-existing backlog
behaves identically to `latest` without the join race.

## Consequences
- Checkout's HTTP response is no longer a synchronous completion guarantee — any
  client polling `GET /api/orders/{id}` (or a future webhook/notification) needs to
  observe the terminal state, not assume the 200 from `/checkout` means "done."
- A payment refund is now a real code path exercised by this project, not just
  inventory release — `OrderSagaOrchestratorTest` proves it's called, and that a
  refund failure doesn't block cancellation (same non-cascading principle as
  inventory release, docs/adr/0014).
- Two new topics, two new dead-letter topics, and two new consumer groups exist in
  this system now; each mirrors the `order-events` cluster-durability guarantees
  (replication factor 3, `min.insync.replicas=2` — docs/adr/0013).
- `shipping-service`'s `cancel` endpoint (the plan's explicit "compensation (cancel
  shipment)" ask) is a real, tested capability but isn't automatically invoked by this
  project's own Saga — a failed shipment *request* never created a shipment to
  cancel. It exists for whichever later step, or human operator, needs to reverse an
  already-created one.

## Alternatives rejected
- **Keep shipment synchronous, add a `@KafkaListener` elsewhere just to satisfy the
  checklist**: rejected — would make the concept exercise decorative rather than
  load-bearing; the whole point is that shipment's real-world latency doesn't belong
  on a request thread.
- **Combine the DLT publish and the business-failure event into one mechanism (e.g.,
  have order-service consume the DLT directly)**: rejected — conflates an ops-recovery
  concern (replay a poison message) with a business concern (tell the Saga to
  compensate); different audiences, different lifecycles, and coupling order-service
  to shipping-service's internal DLT topic name would leak an implementation detail
  across the service boundary.
- **Test against the real `shipment-events` topic with a fixed group id**: rejected —
  see the reproduced failures above; a throwaway topic per test run is simpler and
  more reliable than trying to make a shared, ever-growing topic behave
  deterministically under concurrent test contexts.
