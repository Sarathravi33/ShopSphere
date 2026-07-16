# 0006. Keyset (seek) pagination over OFFSET-based pagination

## Context
The product listing endpoint (`GET /api/products`) needs pagination. The two standard
approaches are OFFSET/LIMIT (page number × page size) and keyset/seek pagination
(cursor = last-seen id, "give me rows after this one").

## Decision
Use keyset pagination: `GET /api/products?cursor=<lastSeenId>&size=<n>`, implemented by
hand against `EntityManager`/`CriteriaBuilder` (`ProductRepositoryImpl.searchKeyset`)
rather than via Spring Data's `Specification`-executor `Page<T>` return type. The page
result fetches `size + 1` rows to derive `hasMore` without ever running a `COUNT(*)`
query.

## Consequences
- Query cost stays flat as the catalog grows — `WHERE id > :cursor ORDER BY id LIMIT
  :size` uses the primary key index directly, regardless of how deep into the catalog
  you page. An `OFFSET 100000` query, by contrast, still has to walk (and discard)
  100,000 rows server-side before returning anything.
- No `COUNT(*)` query at all, which is itself expensive on a large table and was the
  second cost OFFSET-style pagination usually carries (`Page<T>` needs a total count to
  report `totalElements`/`totalPages`).
- The trade-off: no "jump to page 47" — keyset pagination only supports "next" (and,
  if built out further, "previous" via a reversed comparison), never arbitrary page
  numbers. Acceptable here; a product catalog's real usage pattern is scroll/paginate
  forward, not jump to an arbitrary page number.
- Had to bypass Spring Data's `JpaSpecificationExecutor.findAll(Specification,
  Pageable)` entirely for this — that method *always* issues a count query internally
  once a `Pageable` is passed, regardless of whether the caller reads
  `getTotalElements()`. There's no way to get a Specification-driven `Slice<T>` (a
  count-free paged result) through that interface, so a custom repository fragment
  (`ProductRepositoryCustom`/`ProductRepositoryImpl`) applies the same `Specification`
  predicates by hand against a manually-built `CriteriaQuery`, keeping the filter logic
  shared with the JPA-backed search path while controlling execution precisely.

## Alternatives rejected
- **OFFSET/LIMIT via `Page<T>`**: simplest to wire up (built into Spring Data), and
  fine for the "page a handful of admin screens" case, but wrong default for a
  customer-facing catalog listing expected to scale — this is exactly the plan's stated
  reason for choosing keyset pagination as the concept to land here.
- **Spring Data `Slice<T>` from a derived query method**: works for simple queries, but
  isn't available through `JpaSpecificationExecutor`, and this endpoint needs the
  dynamic multi-filter Specification composition — hence the hand-rolled criteria query.
