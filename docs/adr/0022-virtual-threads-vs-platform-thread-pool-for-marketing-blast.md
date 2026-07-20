# 0022. Virtual threads vs a bounded platform-thread pool for the marketing-blast fan-out

## Context
Phase 8's concept checklist asks for hands-on virtual-thread usage (Java 21 — the
reason this whole project pinned Java 21 from Phase 0) contrasted against a bounded
platform-thread pool, on a workload where the difference actually matters: high
fan-out, I/O-bound work. `MarketingBlastService` models sending a promotional message
to `subscriberCount` simulated subscribers, each send blocking for a simulated
provider round trip (`NotificationSenderClient`, `Thread.sleep`-based, **not**
instant — an instant no-op send would make both executors look identical and the
comparison meaningless).

## Decision
`MarketingBlastService` exposes both:
- `runWithPlatformThreadPool`: `Executors.newFixedThreadPool(200)` — a realistic bound
  for a platform-thread pool (each platform thread costs real OS resources; 200 is
  already a lot to keep alive concurrently).
- `runWithVirtualThreads`: `Executors.newVirtualThreadPerTaskExecutor()` — one virtual
  thread per subscriber, no pooling/bounding at all, since virtual threads are cheap
  enough not to need it for this fan-out size.

Both use Java 21's `ExecutorService extends AutoCloseable`, so a try-with-resources
block submits all tasks and `close()` blocks until every task completes — no manual
`awaitTermination` bookkeeping.

## Real measured numbers
`MarketingBlastBenchmarkTest` (pure unit test, no Spring context — `MarketingBlastService`
constructed directly against a real `NotificationSenderClient` with `simulatedLatencyMillis=50`)
ran 5000 simulated subscribers through both executors in the same JVM run, logged the
elapsed milliseconds, and asserted virtual < platform and virtual < 1000ms < platform.
Run three times to confirm the result wasn't a fluke:

| Run | Platform pool (200 threads) | Virtual threads | Speedup |
|---|---|---|---|
| 1 | 1584 ms | 509 ms | 3.1x |
| 2 | 1508 ms | 499 ms | 3.0x |
| 3 | 1538 ms | 580 ms | 2.7x |

The shape is exactly what the theory predicts: 5000 tasks over a 200-thread pool
means 25 sequential batches of the 50ms blocking sleep — `⌈5000/200⌉ × 50ms ≈ 1250ms`
minimum, consistent with the ~1.5s observed (plus scheduling overhead). Virtual
threads run all 5000 concurrently (each parked, not blocked, during the sleep), so
total wall time stays close to a single 50ms window plus JVM/GC noise — consistent
with the observed ~500ms.

## Why this specific workload shape, and why it wouldn't show the same result on CPU-bound work
Virtual threads win here specifically because the blocking operation
(`Thread.sleep`, standing in for a network wait) parks the underlying carrier thread
rather than occupying it — a platform-thread pool has no equivalent unblocking
mechanism, so a bounded pool is a hard ceiling on concurrency regardless of how much
the threads are actually waiting versus computing. This result would not replicate on
CPU-bound work (e.g. a tight computational loop with no blocking calls) — virtual
threads provide no benefit there, since the bottleneck becomes actual CPU core count,
which virtual threads don't create more of. This is *why* the benchmark deliberately
uses a real blocking sleep rather than a busy loop.

## Consequences
- `POST /api/notifications/marketing-blast` exposes both executor types over HTTP
  (`MarketingBlastRequest.ExecutorType`) purely as a live, hittable demo of the same
  comparison — the actual proof is the benchmark test's measured numbers above, not
  the HTTP response.
- `default-platform-pool-size` (200) is configurable
  (`notification.blast.default-platform-pool-size`) since the "realistic bound" for a
  platform pool is a judgment call, not a fixed constant — a production system would
  size it against actual available memory/OS thread limits.
- This is the only place in the project so far that uses a raw
  `Executors.newVirtualThreadPerTaskExecutor()` directly rather than relying on
  Spring's `@Async` default executor (contrast docs/adr/0021's `notifyOpsChannelAsync`,
  which deliberately uses the plain `@Async` default) — the two ADRs together cover
  both ends of "let Spring pick" vs "deliberately choose and benchmark an executor."

## Alternatives rejected
- **A single benchmark run, no repetition**: rejected — a one-off measurement can't
  distinguish a real, reproducible effect from noise; running 3 times and observing a
  consistent ~2.7-3.1x speedup is what makes the numbers trustworthy enough to write
  into an ADR.
- **Benchmark inside a `@SpringBootTest`**: rejected — `MarketingBlastService` only
  depends on `NotificationSenderClient`, both plain constructible objects; booting a
  full Spring context (and its own thread pools, Kafka consumer, etc.) would add noise
  to a measurement that's supposed to isolate executor behavior specifically.
- **Use a busy-CPU-loop workload instead of simulated I/O latency**: rejected — would
  make virtual threads look no better than platform threads (per the theory above),
  which is a true but *wrong lesson* for what this ADR is meant to teach — virtual
  threads' actual advantage is I/O-bound fan-out, not raw computation.
