# 0007. N+1 fix: `@EntityGraph`, plus disabling Open Session In View

## Context
`DemoOrder` → `DemoOrderItem` → `Product` is a classic two-level association. Loading
an order and then touching each item's product with only `@ManyToOne(fetch = LAZY)`
in place produces one query for the order, one for the items collection, and one more
per distinct item's product — reproduced concretely in
`OrderDemoNPlusOneTest.naiveLoadIssuesOneQueryPerItem` (asserts exactly 7 queries for
one order with 5 items).

## Decision
Two changes, together:
1. `DemoOrderRepository.findByIdWithItemsAndProducts` uses
   `@EntityGraph(attributePaths = {"items", "items.product"})` on top of an explicit
   JPQL `@Query`, collapsing the load to a single SQL query (joins under the hood).
   `OrderDemoService` (the only path the controller calls) uses this method — the naive
   `findById` path is kept in the service *only* so the test can still reproduce the
   original problem, and is never routed from `OrderDemoController`.
2. `spring.jpa.open-in-view: false` globally. Open Session In View (Spring Boot's
   default) keeps the Hibernate session open through the whole request, including view
   rendering — which means a lazy load that "should" fail can quietly succeed wherever
   it happens to be touched, hiding exactly this kind of N+1 until it shows up as a
   production latency problem instead of a local test failure.

## Consequences
- `OrderDemoNPlusOneTest.fixedLoadIssuesExactlyOneQuery` proves the fix numerically (1
  query), not just "it doesn't throw" — the actual measurable property this ADR claims.
- With OSIV off, every lazy access in this codebase must happen inside an explicit
  `@Transactional` service method, before mapping to a DTO — which is already how
  `OrderDemoService`/`JpaProductSearchService` are written, so this is enforcing an
  existing convention rather than requiring new code.
- The general fix technique (`@EntityGraph`, or equivalently `JOIN FETCH` in a JPQL
  query) only solves this for a load path that fetches a *known, bounded* set of
  associations for a *single* aggregate root by id. It's not a substitute for judgment
  on collection sizes — fetch-joining a one-to-many with tens of thousands of children
  would just move the cost from "N round trips" to "one very large result set"; still
  worth catching, just a different failure mode than this one.

## Alternatives rejected
- **`@BatchSize` (Hibernate batch fetching)**: would reduce N queries down to
  `ceil(N / batchSize)` instead of collapsing to 1 — a real option when the aggregate
  spans multiple queries by design, but strictly worse than a single fetch-joined query
  when (as here) you already know exactly which associations you need for a single
  entity load.
- **Leave Open Session In View on**: rejected specifically because it would have let
  the *naive* path "work" (no `LazyInitializationException`) without ever surfacing the
  N+1 as a problem — the opposite of what this exercise is for.
