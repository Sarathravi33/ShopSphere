# 0023. notification-service reacts by choreography, not orchestration

## Context
docs/adr/0014 chose orchestration for checkout: `OrderSagaOrchestrator` directly calls
pricing, inventory, payment, and shipment in a known sequence, because checkout is a
single well-defined business process where every step's outcome determines the next
step. notification-service is a different shape of problem entirely — Phase 8's
concept checklist asks for it to be built as a **choreography** example specifically,
so the project has a real, working instance of both patterns to compare, not just one
described in an ADR's "alternatives rejected" section.

## Decision
`OrderEventNotificationListener` subscribes to `order-events` independently. It has no
knowledge of, and is never called by, `OrderSagaOrchestrator` or any other saga
participant — order-service publishes `ORDER_COMPLETED` onto its outbox (docs/adr/0015)
purely because that's part of *its own* completed-order bookkeeping, with zero
awareness that notification-service (or anything else) is listening. Adding a second,
third, or tenth independent subscriber to `order-events` (an analytics service, a
loyalty-points service, a fraud-review trigger) requires **no change whatsoever** to
order-service — this is choreography's defining property, and the reason it was
chosen here: the set of things that react to an order completing is open-ended and
unbounded, unlike checkout's fixed, known sequence of four collaborators.

## Why this is the right call specifically for notifications, not just "the other option"
The orchestration-vs-choreography trade-off documented in docs/adr/0014 turns on one
question: is the set of participants closed and sequence-dependent (orchestration
fits), or open-ended and independent (choreography fits)? Checkout is unambiguously
the former — a shipment can't be created before payment succeeds, and the caller needs
a single synchronous answer. Notification is unambiguously the latter — nothing about
"send a confirmation email" depends on or blocks anything else that might also want to
react to `ORDER_COMPLETED`, and no caller is waiting synchronously on notifications
being sent at all (the checkout HTTP response has already returned by the time
notification-service processes the event, likely by several seconds).

## Consequences
- notification-service can be deployed, scaled, or taken down independently of
  order-service with zero coordination required on order-service's side — proven
  concretely by docs/adr/0020's 3-instance rebalance exercise, which never touched
  order-service at all.
- The cost choreography imposes (per docs/adr/0014's own trade-off framing) applies
  here too: understanding "everything that happens when an order completes" now means
  checking every independent consumer of `order-events`, not reading one orchestrator
  class top to bottom. Acceptable for notification-service specifically because it is,
  by design, one interchangeable reactor among a future open set — not a step whose
  absence would leave checkout itself incomplete.
- notification-service has no compensating action and no failure path that propagates
  back to order-service — a notification that permanently fails to send (e.g. exhausts
  retries) has nothing to compensate; the order is already `COMPLETED` regardless of
  whether the customer was successfully emailed about it.

## Alternatives rejected
- **Have `OrderSagaOrchestrator` call a `NotificationClient` directly (orchestration
  style, matching checkout's other steps)**: rejected — would make order-service's
  saga responsible for knowing about every future notification-style reactor, and
  would incorrectly make checkout's completion synchronously depend on a notification
  send succeeding, when in reality a failed email should never block or roll back an
  otherwise-successful order.
- **A dedicated `order-completed-notifications` topic, separate from `order-events`**:
  rejected — `order-events` already carries the `ORDER_COMPLETED` event
  order-service produces for its own purposes (docs/adr/0015); introducing a second,
  notification-specific topic that order-service would need to *also* publish to
  would reintroduce exactly the coupling choreography is meant to avoid. Consuming the
  same topic multiple independent subscribers already use is the pattern being
  demonstrated.
