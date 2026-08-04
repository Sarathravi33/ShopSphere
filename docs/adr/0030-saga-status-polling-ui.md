# 0030. Polling (not WebSockets/SSE) for order status on the frontend

## Context
Phase F4 (`ui-implementation-plan.md`) needs `/orders/:id` to observe order-service's
checkout Saga reach a terminal outcome. As of Phase 7 on the backend,
`POST /api/orders/checkout` returns `PAYMENT_CHARGED` synchronously — shipment creation
is a genuinely asynchronous, Kafka-driven step (`docs/adr/0019` on the backend side) —
and the order settles to `COMPLETED` or `CANCELLED` "a moment later," with no push
mechanism of any kind between order-service and any client. The frontend has to decide
how to observe that eventual settlement.

## Decision
Plain polling: `OrderStatusComponent` calls `GET /api/orders/{id}` on a fixed interval
(1500ms) via RxJS `interval` + `switchMap`, stopping via `takeWhile` the moment the
order reaches a terminal status (`COMPLETED`/`CANCELLED`, per `order.model.ts`'s
`isTerminalOrderStatus`).

```ts
readonly order = toSignal(
  this.route.paramMap.pipe(
    map(params => Number(params.get('id'))),
    switchMap(id =>
      interval(POLL_INTERVAL_MS).pipe(
        startWith(0),
        switchMap(() => this.orderService.getById(id).pipe(catchError(() => EMPTY))),
        takeWhile(order => !isTerminalOrderStatus(order.status), true),
      ),
    ),
  ),
  { initialValue: null },
);
```

## Why polling, not WebSockets/SSE
- **Matches the backend's own design, not a mismatch to paper over.** The backend
  itself chose Kafka + eventual settlement over a synchronous "wait for shipment"
  call specifically so `checkout` returns fast (`docs/adr/0019`). There is no
  push-capable channel anywhere in this system today — introducing one (a WebSocket
  gateway, SSE endpoint) purely for this one screen would be new backend
  infrastructure with no other consumer, for a problem that resolves in "a moment."
- **The polled resource is cheap and idempotent.** `GET /api/orders/{id}` is a single
  indexed read (`OrderRepository.findWithItemsById`) with no side effects — polling it
  repeatedly costs nothing the backend wasn't already built to handle.
- **The wait window is short and bounded.** README's own description ("a moment
  later") and the actual Saga steps involved (a Kafka round trip through
  shipping-service and back) mean this resolves in low single-digit seconds in
  practice — not a long-lived subscription a persistent connection would meaningfully
  improve.

## Why `switchMap` at the outer (route-param) level specifically
`switchMap` on `route.paramMap` means navigating from `/orders/1` to `/orders/2` (e.g.
via browser back/forward, or a future "view another order" link) cancels the first
order's polling loop outright rather than leaving it running underneath the new one —
two orders' polls interleaved would be a real bug (wrong order's data landing in the
signal), not just wasted requests.

## Why `takeWhile(..., true)`, not a manual "stop" flag
`takeWhile`'s second argument (`inclusive`) emits the value that fails the predicate
once, then completes the observable — exactly "show the terminal state, then stop
polling," in one operator, with no extra component-level boolean to track or forget to
check. A manually-tracked `stopped` flag gated by an `if` inside the poll callback is
the same behavior expressed as mutable state instead of a stream property; per
`docs/adr/0028`'s general preference, letting the pipeline express the invariant
structurally means there's no code path that could poll forever by omission.

## Why a single failed poll doesn't kill the whole loop
`catchError(() => EMPTY)` around each individual `getById` call means one transient
network error skips that tick's emission (the signal just keeps its last known value)
rather than erroring the entire `toSignal`-backed observable — since `toSignal`
otherwise turns an upstream error into a thrown value on every subsequent read of the
signal (confirmed by reading `@angular/core`'s own `toSignal` implementation), an
unrecovered error here would permanently break the page on one bad poll, not just skip
a beat.

## Consequences
- A future genuine need for real-time push (e.g., a live admin dashboard watching many
  orders at once) would be a good trigger to revisit this — polling N different orders
  independently doesn't scale the way a single multiplexed push channel would.
- The 1500ms interval is a judgment call, not a measured optimum — tune it if the
  Saga's real observed settlement time changes meaningfully from what Phase 7's own
  live verification showed.

## Alternatives rejected
- **WebSockets or Server-Sent Events**: rejected — no existing push infrastructure
  anywhere in this backend, and building one for a single short-lived screen would be
  new architectural surface area with no other justification.
- **A single one-shot `setTimeout` guess at when the Saga "should" be done**: rejected
  — the Saga's completion time isn't a fixed constant (network/Kafka timing varies),
  and guessing wrong either shows a stale status too early or makes the user wait
  needlessly past actual completion.
