# 0017. `PriorityBlockingQueue` for expedited-first fulfillment dispatch

## Context
Every completed order needs to reach fulfillment dispatch, but expedited orders should
jump ahead of standard ones — a strict two-tier priority, not a separate queue per
tier (which would need its own coordination for "always drain the expedited queue
first, but don't starve standard orders forever" — the exact problem a single ordered
queue with a total-order comparator solves directly). Multiple `checkout-fanout`
threads (docs/adr/0016) can complete orders and enqueue fulfillment tickets
concurrently.

## Decision
`FulfillmentDispatchQueue` wraps a `java.util.concurrent.PriorityBlockingQueue<FulfillmentTicket>`
with a comparator that orders `expedited` (true first) ahead of `enqueuedAt` (earlier
first) — a strict total order, so there's never an arbitrary tie to break. Every
`OrderSagaOrchestrator.checkout` call enqueues a `FulfillmentTicket` for the completed
order, expedited or not, into this single queue.

## Why `PriorityBlockingQueue`, not `PriorityQueue` plus a hand-rolled lock
`java.util.PriorityQueue` is not thread-safe — concurrent `offer`/`poll` calls from
multiple `checkout-fanout` threads would corrupt its internal heap. The straightforward
fix would be wrapping every method in a `synchronized` block (or a `ReentrantLock`,
per docs/adr/0010's reasoning about lock choice), but the JDK already ships exactly
this: an unbounded, thread-safe priority queue with a blocking `take()`/timed
`poll(timeout, unit)`. Re-implementing synchronization around `PriorityQueue` here
would just be reproducing `PriorityBlockingQueue` with more code and more chances to
get it wrong — the right call for a senior engineer is recognizing the JDK already
solved this, not proving you can hand-roll it.

## Proof
`FulfillmentDispatchQueueTest` proves two things without a Spring context:
1. Tickets enqueued out of priority order (standard, standard, expedited, standard,
   expedited) dispatch back out fully re-sorted: both expedited tickets first (in the
   order they were enqueued relative to each other), then the three standard ones (in
   FIFO order).
2. Four threads concurrently enqueueing 50 standard tickets each (200 total), followed
   by two expedited tickets enqueued last, still dispatch the two expedited tickets
   first — proving the priority ordering holds under real concurrent producers, not
   just when exercised single-threaded — and the total count drained matches exactly
   what was enqueued (no lost or duplicated ticket).

## Consequences
- A single queue serves both tiers; there's no separate "starvation" logic to write
  or reason about — the comparator's total order is the only rule.
- The queue is unbounded — a runaway backlog of undispatched tickets (e.g., the actual
  dispatch consumer being down) grows memory without limit. Acceptable for this
  exercise; a production system would likely bound it and decide what happens when
  full (reject the checkout? persist the backlog instead of holding it in memory?).
- Nothing here is persisted — a service restart loses whatever tickets were sitting in
  the queue. A production fulfillment dispatch queue would need to be backed by
  something durable (a database table polled similarly to the outbox, or a Kafka
  topic/partition per tier) — this in-memory structure exists to demonstrate the data
  structure choice, not to be the final production design for fulfillment dispatch.

## Alternatives rejected
- **`PriorityQueue` + `synchronized`/`ReentrantLock` wrapper**: rejected — see above,
  this is strictly worse than the JDK's own equivalent for no benefit.
- **Two separate queues (expedited, standard), drain expedited first**: rejected —
  works, but pushes the "don't starve standard forever" concern onto whatever drains
  the queues, instead of encoding it once in a comparator.
- **A single FIFO queue with no priority at all**: rejected outright — defeats the
  entire point of `Order.expedited`.
