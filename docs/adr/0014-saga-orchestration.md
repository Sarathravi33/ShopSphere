# 0014. Explicit orchestrated Saga for checkout, not a saga framework or 2PC

## Context
Checkout spans four services' worth of state: pricing (pricing-service), inventory
(inventory-service), payment, and shipment (both stubbed — see docs/adr/0015). No
distributed transaction can span all four safely — a two-phase commit across
independently-deployed services with independently-managed databases isn't something
Postgres/HTTP gives us for free, and even where XA is technically available it couples
services' availability together in a way that defeats the point of splitting them out.
Something has to coordinate the steps and undo the ones that already succeeded when a
later one fails.

## Decision
`OrderSagaOrchestrator.checkout(CheckoutRequest)` is a plain Java method, not a saga
framework (Axon, Camunda, etc.) and not a choreography of events triggering each other.
It calls each collaborator in sequence — pricing quote, inventory reservation, payment
charge, shipment creation — and on any failure past the point the `Order` row exists,
runs compensation for whatever had already succeeded, in reverse order, before
re-throwing `SagaFailedException`. Every local state transition
(`OrderService.updateStatus`/`completeOrder`) is its own short `@Transactional` write;
no step holds a database transaction open across a remote HTTP call.

## Why orchestration, not choreography
Choreography (each service reacts to the previous one's event) spreads the "what
happens next" logic across every service involved — understanding the full checkout
flow means reading N services' event handlers and inferring the sequence from them.
Orchestration keeps that sequence in one place, readable top to bottom in
`OrderSagaOrchestrator`, at the cost of order-service needing to know about (and call)
every other participant directly. For a single, well-defined business process like
checkout — not an open-ended set of subscribers — that trade favors orchestration.

## Why an explicit state machine, not a framework
A saga framework buys retry/persistence/timeout machinery, but hides the actual
sequence of steps and compensations behind its own DSL and runtime — exactly the part
of this exercise worth understanding by writing it directly. `OrderStatus` (`PENDING`
→ `INVENTORY_RESERVED` → `PAYMENT_CHARGED` → `SHIPMENT_CREATED` → `COMPLETED`, or
→ `COMPENSATING` → `CANCELLED`) is persisted on the `Order` row itself, so the order's
current saga state is always a normal column, queryable without any framework-specific
tooling.

## Compensation is reverse-order, and failures during compensation don't cascade
`OrderSagaOrchestrator.releaseInReverseOrder` undoes inventory reservations in the
reverse of the order they were made — the standard compensating-transaction rule.
Critically, if releasing one SKU's reservation itself fails (inventory-service down,
network partition, whatever), that failure is logged and audited as
`COMPENSATION_FAILED`, not rethrown — one bad release must not stop the rest of the
rollback from running. This deliberately leaves a real oversell risk on the table for
that one SKU, surfaced for manual reconciliation via the audit log, rather than either
silently swallowing it or letting it abort compensation for every other line item.
`OrderSagaOrchestratorTest` proves the reverse-order release sequence with Mockito's
`InOrder`, and proves a partial-reservation failure (item 2 of 2 fails) releases only
the one line that actually succeeded (item 1), not both.

## Consequences
- The full checkout sequence and every compensating action are readable in one class.
- order-service must know about and directly call every saga participant — adding a
  fifth step means editing `OrderSagaOrchestrator`, not registering a new subscriber.
- No distributed transaction exists anywhere; every intermediate state is a real,
  committed row, so a crash mid-saga leaves the order in a legible, queryable status
  rather than an ambiguous in-flight state. Recovering from a crash mid-saga (e.g. an
  order stuck in `COMPENSATING`) is out of scope here — a production system would need
  a reconciliation job that resumes or forcibly cancels orders stuck in a
  non-terminal state past some age.
- A compensation failure is possible and handled by not cascading, but it is not
  automatically retried — see the manual-reconciliation note above.

## Alternatives rejected
- **Two-phase commit / XA across services**: rejected — no such distributed
  transaction coordinator exists across these services' independent Postgres
  instances, and even where technically possible, it couples every participant's
  availability together.
- **Choreography (event-driven, each service reacts to the last)**: rejected for this
  single well-known process — see "Why orchestration" above. (Choreography-style
  events *are* used downstream of a completed checkout — see docs/adr/0015's outbox
  event — just not to drive the saga's own steps.)
- **A saga framework (Axon, Camunda, etc.)**: rejected for this exercise — see "Why an
  explicit state machine" above.
