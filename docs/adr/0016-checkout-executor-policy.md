# 0016. Bounded `ThreadPoolExecutor` with `CallerRunsPolicy` for checkout fan-out

## Context
Every checkout request drives the full Saga: a pricing quote, N inventory
reservations, a payment charge, a shipment creation — several sequential remote calls
per request. A burst of concurrent checkout requests, if each just ran on its own
Tomcat request thread, would generate a proportional burst of concurrent load against
inventory-service and pricing-service, with nothing in order-service limiting how much
concurrent downstream load one burst can create.

## Decision
`CheckoutExecutorConfig` provisions a fixed-size `ThreadPoolExecutor` (core = max = 4,
from `order.checkout.fan-out.core-pool-size`/`max-pool-size`) backed by a bounded
`ArrayBlockingQueue` (capacity 8, from `order.checkout.fan-out.queue-capacity`) and
`ThreadPoolExecutor.CallerRunsPolicy` as its rejection handler.
`CheckoutFanOutService.submit` runs every checkout through this executor and blocks
(with a timeout) for the result, rather than running the Saga directly on the
request thread.

## Why a bounded queue, and why `CallerRunsPolicy` specifically
An unbounded queue (`Executors.newFixedThreadPool`'s default) would accept unlimited
backlog under a sustained burst — the pool never rejects, but memory grows without
bound and queued requests wait arbitrarily long, which just moves the problem instead
of solving it. A bounded queue with the default `AbortPolicy` would instead throw
`RejectedExecutionException` once both the pool and queue are full — correctly
bounded, but the excess request is simply dropped/failed with no backpressure signal
to whoever is generating the burst. `CallerRunsPolicy` does something different: it
runs the rejected task synchronously, on the thread that tried to submit it (here, the
Tomcat request thread). That thread is now busy running one checkout instead of
accepting new HTTP connections — which is exactly backpressure: the burst's source
feels the system slow down, rather than either an unbounded queue or silently dropped
work.

## Proof, not just configuration
`CheckoutExecutorPolicyTest` constructs the same kind of executor with small,
deterministic numbers (core = max = 2, queue capacity = 2) and proves, using latches
rather than timing:
1. Two long-running tasks occupy both pool threads.
2. Two more fill the bounded queue without running.
3. A fifth task, submitted while both the pool and queue are full, executes
   synchronously on the *submitting* thread — proven by comparing
   `Thread.currentThread().getName()` before and inside the task — and the pool size
   never exceeds its configured max.

## Consequences
- Checkout throughput under sustained heavy load is explicitly capped at
  (max-pool-size + queue-capacity) requests genuinely in flight at once, plus however
  many additional requests are willing to block running the Saga themselves via
  `CallerRunsPolicy` — inventory-service and pricing-service never see more concurrent
  load from order-service than that.
- A caller-run checkout still completes correctly — `CallerRunsPolicy` doesn't fail
  the request, it just makes the caller (here, the request thread) do the work
  directly, which is functionally identical to the Saga running inline, just under
  contention.
- Sustained overload degrades request-acceptance latency (Tomcat threads tied up
  running Sagas via `CallerRunsPolicy`) rather than failing fast — a deliberate
  trade favoring "slow but correct" over "fast rejection." A system prioritizing fast
  failure over graceful degradation might prefer `AbortPolicy` with a client-visible
  503 instead.

## Alternatives rejected
- **Unbounded queue**: rejected — removes backpressure entirely, trading it for
  unbounded memory growth and unbounded latency under sustained load.
- **`AbortPolicy` (the JDK default)**: rejected — correctly bounded, but drops excess
  work with no attempt to actually get it done; a client-facing 503 might be
  appropriate for some systems, but this project's goal was to explore graceful
  degradation via `CallerRunsPolicy`, not fail-fast rejection (contrast with
  docs/adr/0010's admission gate, which *does* choose fail-fast for a different
  reason: protecting the DB connection pool from a single hot key, not general
  throughput shaping).
- **`DiscardPolicy`/`DiscardOldestPolicy`**: rejected outright — silently dropping a
  checkout request (the newest, or the oldest still-queued one) is unacceptable for a
  flow that charges customers and reserves stock.
