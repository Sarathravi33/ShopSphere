# 0018. Resilience4j CircuitBreaker + ThreadPoolBulkhead tuning for payment-service

## Context
payment-service wraps two calls order-service's Saga depends on: a fraud-check vendor
call and the actual payment gateway charge. Two independent risks exist: (1) the
gateway itself can be unhealthy, and repeatedly retrying a doomed call wastes time and
capacity on both sides; (2) a slow (not failed — a real vendor call can just be slow)
fraud-check dependency must never be able to starve the gateway's own capacity, since
one is a strictly separate concern from the other.

## Decision
Two Resilience4j patterns, both directly annotated on the client methods (no
self-invocation — `PaymentService`, a different bean, calls the annotated
`PaymentGatewayClient`/`FraudCheckClient` methods, so the Spring AOP proxy applies
correctly to both annotations on the same method):

- **`@CircuitBreaker(name = "paymentGateway")`** on `PaymentGatewayClient.charge` —
  opens the circuit once gateway calls fail too often, so further calls fail
  immediately (`CallNotPermittedException`) instead of every caller waiting out a
  doomed call.
- **`@Bulkhead(name = "paymentGateway", type = THREADPOOL)`** on the same method, and
  **`@Bulkhead(name = "fraudCheck", type = THREADPOOL)`** on `FraudCheckClient.check` —
  two entirely separate bounded thread pools, so fraud-check latency can never eat
  into gateway capacity.

### The specific thresholds, and why
```yaml
resilience4j:
  circuitbreaker:
    instances:
      paymentGateway:
        sliding-window-type: COUNT_BASED
        sliding-window-size: 10
        minimum-number-of-calls: 5
        failure-rate-threshold: 50
        wait-duration-in-open-state: 5s
        permitted-number-of-calls-in-half-open-state: 3
        automatic-transition-from-open-to-half-open-enabled: true
  thread-pool-bulkhead:
    instances:
      paymentGateway:
        core-thread-pool-size: 4
        max-thread-pool-size: 4
        queue-capacity: 4
      fraudCheck:
        core-thread-pool-size: 2
        max-thread-pool-size: 2
        queue-capacity: 2
```

- **`sliding-window-size: 10` / `minimum-number-of-calls: 5`**: the circuit only
  evaluates once at least 5 calls have landed in the last 10 — enough to not trip on a
  single unlucky failure early on, small enough that a genuine outage still opens the
  circuit within a handful of requests, not hundreds.
- **`failure-rate-threshold: 50%`**: a coin-flip's worth of failures is already a bad
  sign for a payment gateway (unlike, say, a best-effort cache lookup, where a much
  higher threshold might be tolerable) — chosen deliberately strict for a call this
  consequential.
- **`wait-duration-in-open-state: 5s`**: short enough to keep this project's tests and
  local demos fast; a production deployment would tune this against the gateway's own
  typical outage/recovery time (seconds to minutes, not this local-dev value).
- **`permitted-number-of-calls-in-half-open-state: 3`**: a small trial batch before
  fully trusting the gateway again — enough to not re-open on one lucky success, small
  enough to not resume full traffic against a gateway that's still unhealthy.
- **`paymentGateway` pool (4 core/max, queue 4) vs `fraudCheck` pool (2 core/max, queue
  2)**: deliberately different sizes, not just different instances — this is what
  makes `PaymentGatewayBulkheadIsolationTest`'s proof convincing: the pools aren't
  accidentally sharing capacity from a shared default, they're genuinely
  independently-sized resources.

## Why `ThreadPoolBulkhead`, not `SemaphoreBulkhead`
A `SemaphoreBulkhead` limits concurrent calls but still runs them on the *caller's own
thread* — it bounds concurrency, not thread-pool isolation. The stated goal here is
specifically "a slow fraud-check vendor can't starve payment-gateway capacity," which
requires the two calls to run on genuinely separate executors; only `ThreadPoolBulkhead`
gives that. The cost is real: annotated methods must return `CompletionStage` (here,
`CompletableFuture`), pushing async plumbing into `PaymentService`, which is the
trade-off this project accepted for a correctness property `SemaphoreBulkhead` can't
provide.

## A non-obvious Resilience4j behavior this project hit while testing it
`@Bulkhead(type = THREADPOOL)`'s Spring AOP aspect **never throws synchronously on
rejection** — even though `ThreadPoolBulkhead.submit()` itself does. The aspect catches
`BulkheadFullException` and returns an already-exceptionally-completed
`CompletableFuture` instead, so a rejected call looks identical, at the call site, to
an accepted one that will later fail — the exception only surfaces via `.get()`/`.join()`
on the returned future, or (as `PaymentGatewayBulkheadIsolationTest` uses, to check
synchronously without waiting out simulated latency) `future.isCompletedExceptionally()`
immediately after the call returns. A first draft of that test assumed the exception
would throw directly from the annotated method call and consistently saw 6/6 "accepted"
with no rejections — genuinely reproduced here, not a hypothetical, and the reason
`PaymentService.await()` unwraps `ExecutionException` from `future.get(...)` rather
than expecting a direct throw.

## Consequences
- The gateway fails fast once genuinely unhealthy, rather than every caller queuing up
  behind a doomed call.
- Fraud-check and gateway capacity are provably independent — `PaymentGatewayBulkheadIsolationTest`
  saturates `fraudCheck`'s pool with 2-second calls and proves `paymentGateway` calls
  still complete in a small fraction of that time.
- order-service's Saga (docs/adr/0014) must treat *any* exception from `PaymentClient.charge`
  — not just a business decline — as a reason to compensate; `OrderSagaOrchestrator`
  wraps the charge call and compensates on `PaymentServiceBusyException` (429),
  `PaymentGatewayCircuitOpenException` (503), and `PaymentGatewayFailedException` (502)
  exactly like it does on a plain `approved=false` decline.
- These numbers are tuned for a fast local demo/test, explicitly not production
  values — see the per-field reasoning above for what a real deployment should
  reconsider (mainly `wait-duration-in-open-state`).

## Alternatives rejected
- **`SemaphoreBulkhead` for both calls**: rejected — see above, doesn't provide actual
  thread-pool isolation, which was the whole point.
- **One shared `ThreadPoolBulkhead` for both calls**: rejected outright — defeats the
  purpose; a slow fraud-check call would occupy a thread the gateway call needed.
- **No CircuitBreaker, rely on the caller's own timeout**: rejected — a timeout limits
  how long one call waits, but doesn't stop the *next* caller from also waiting out a
  doomed call; only a CircuitBreaker's fail-fast state protects every subsequent
  caller once the gateway is known to be unhealthy.
