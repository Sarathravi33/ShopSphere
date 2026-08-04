# ShopSphere UI — Angular Frontend Implementation Plan

**Goal:** build `shopsphere-ui/`, an Angular 19 client for the ShopSphere platform, using
the same philosophy as the backend `implementation_plan.md` — one concrete frontend
concept landed per phase, against the *real* running backend (through `api-gateway`),
not a mocked API. Where the backend plan proves Kafka/Spring/JVM concepts, this plan
proves Angular/RxJS/frontend-architecture concepts: signals-based state, RxJS
composition, typed reactive forms, functional interceptors/guards/resolvers, lazy
loading, and the UI-side half of distributed-system UX (polling an eventually-consistent
Saga, distinguishing a sync business decline from an async compensation).

This file describes the **target end-state and phase-by-phase build order** — like
`implementation_plan.md`, it is not "what currently exists." Nothing in `shopsphere-ui/`
has been built yet. Once phases land, update `README.md`'s current-state section the
same way every backend phase has been.

---

## 0. Ground rules (same conventions as the backend plan)

- **One concept, one phase, one PR.** Each phase below should be reviewable as a single
  commit/PR against a single screen or cross-cutting concern.
- **ADR discipline continues.** Every non-trivial frontend decision (state management
  choice, polling pattern, error-taxonomy handling, route-guard strategy) gets a short
  ADR in `docs/adr/NNNN-title.md`, continuing the existing sequential numbering — the
  backend plan left off at **0027**, so the first frontend ADR is **0028**.
- **No backend changes assumed.** This plan builds against the APIs that exist *today*
  (enumerated in §3 below, pulled directly from each service's `@RestController`). Where
  a screen wants something the backend doesn't expose (e.g. "list my orders"), the plan
  says so explicitly rather than quietly inventing a new backend endpoint — that's a
  deliberate backend-scope decision for a separate PR, not a frontend one.
- **No real auth exists anywhere in this system.** Every backend service is open, no
  login, no tokens. The "admin" area in this plan is a **client-side-only** route gate
  for UX organization (hiding operational screens behind a nav toggle), not a security
  boundary — call this out explicitly in its ADR so it's never mistaken for real access
  control.

---

## 1. Tech stack

| Layer | Choice |
|---|---|
| Framework | **Angular 19** — standalone components throughout, no `NgModule`s |
| Language | TypeScript (strict mode) |
| State | **Angular Signals** (`signal`/`computed`/`effect`) inside plain injectable services — no NgRx; RxJS is still used for async composition (HTTP streams, debounced search, polling), converted to signals at the service boundary via `toSignal` |
| HTTP | `provideHttpClient(withInterceptors([...]))` — functional interceptors, no class-based `HttpInterceptor` |
| Routing | `provideRouter` with `loadComponent`/`loadChildren` per feature area, functional guards (`CanActivateFn`) and resolvers (`ResolveFn`) |
| Forms | Typed Reactive Forms (`FormGroup<T>`) |
| UI components | **Angular Material** (theming, toolbar, table, form fields, snackbar, progress bar, stepper) |
| Build tool | Angular CLI (esbuild-based application builder, the v19 default) |
| Unit tests | Jasmine/Karma (Angular CLI's default generated setup) |
| E2E smoke test | Playwright (`ng e2e` schematic) — one golden-path test, not full coverage |
| Package manager | npm |

**Why Signals over NgRx:** this app's cross-cutting state is small and shallow (cart
contents, in-flight order status, a client-side "admin mode" flag) — NgRx's
action/reducer/effect ceremony would be pure overhead here. Angular 19's signals are
the framework-native answer to exactly this shape of problem. Full reasoning + what
would tip the decision the other way (e.g. a real undo/redo requirement, time-travel
debugging need) goes in `docs/adr/0028-frontend-state-management.md`.

---

## 2. Where this lives / how it runs

- **New top-level folder `shopsphere-ui/`**, sibling to the Maven modules — its own
  `package.json`, not part of the Maven reactor `pom.xml`.
- **Dev server port 4200** (Angular CLI default) — added to the port table below,
  reusing the existing table's convention (`implementation_plan.md §"Local port
  assignments"` stays the source of truth for backend ports; this table is additive).

| Service | Port | Notes |
|---|---|---|
| shopsphere-ui (dev server) | 4200 | `ng serve`, Angular CLI default |

- **Talks to the backend exclusively through `api-gateway` (`:8081`)**, using its
  existing discovery-locator routing (`/<service-id>/**`, e.g.
  `/catalog-service/api/products`) — the UI never calls a downstream service port
  directly, same principle as "the gateway is the single entry point" in
  `README.md §1`.
- **Local dev: Angular CLI's dev-server proxy (`proxy.conf.json`)** forwards
  `/api-gw/**` on `:4200` to `http://localhost:8081`, so the browser never needs
  `api-gateway` to send CORS headers for local development. A short note in the plan's
  final ADR flags that a real deployment would need `api-gateway` to either serve the
  built UI itself or emit proper CORS headers — genuinely out of scope here, since
  `api-gateway` has no CORS config today and adding one is a backend change.
- **No `customerId`/auth token exists anywhere in the backend.** The UI generates and
  persists a pseudo-identity (a random `cartId`/`customerId` UUID) in `localStorage` on
  first load and reuses it for every cart/checkout call — documented as a stand-in, not
  a real identity system.

---

## 3. Backend API inventory this plan builds against

Pulled directly from each service's `@RestController` (verified against the current
source, not the README's narrative):

| Service | Endpoint | Used by phase |
|---|---|---|
| catalog-service | `GET /api/products` (category/price/inStock/search filters, keyset pagination) | F1 |
| catalog-service | `GET /api/products/{sku}` | F1 |
| catalog-service | `POST /api/products` | F1 (admin: seed a product) |
| cart-service | `GET /api/carts/{cartId}` | F2 |
| cart-service | `POST /api/carts/{cartId}/items` | F2 |
| cart-service | `DELETE /api/carts/{cartId}/items/{productId}` | F2 |
| cart-service | `DELETE /api/carts/{cartId}` | F2 |
| pricing-service | `POST /api/pricing/quote` | F3 |
| order-service | `POST /api/orders/checkout` | F4 |
| order-service | `GET /api/orders/{id}` | F4, F5 |
| inventory-service | `POST /api/inventory` | F6 |
| inventory-service | `GET /api/inventory/{sku}` | F6 |
| inventory-service | `POST /api/inventory/{sku}/decrement` | F6 |
| inventory-service | `POST /api/inventory/{sku}/release` | F6 |
| bulk-import-service | `POST /api/bulk-import/products` (multipart) | F7 |
| bulk-import-service | `GET /api/bulk-import/staged-products` | F7 |
| batch-service | `POST /api/batch/settlement/run` | F7 |
| batch-service | `POST /api/batch/settlement/run-partitioned` | F7 |
| batch-service | `POST /api/batch/price-update/run` | F7 |
| batch-service | `GET /api/batch/settlement/{date}` | F7 |
| notification-service | `GET /api/notifications/recent` | F8 |
| notification-service | `POST /api/notifications/marketing-blast` | F8 |

**Deliberately not called directly:** `payment-service`'s `/api/payments/*` and
`shipping-service`'s `/api/shipments/*` — both are internal Saga participants
(order-service calls them; shipment creation is Kafka-driven, not a synchronous client
call at all). The UI only ever observes their effect indirectly through
`GET /api/orders/{id}`'s status field, which is the correct place to observe a Saga
from a client's perspective — calling them directly from the UI would bypass the Saga
and is exactly the kind of thing worth *not* doing, noted in F4's ADR.

**Known gap, not silently worked around:** there is no "list orders for a customer"
endpoint anywhere. F5 (Order History) is scoped down accordingly — see F5 below.

---

## 4. Phased roadmap

### Phase F0 — Workspace, Shell & HTTP Foundation
**Status: complete.** Built and verified live: `ng build` compiles clean, and with
config-server/discovery-server/api-gateway/catalog-service all running,
`http://localhost:4200/catalog-service/api/products` (through the dev-server proxy)
returned the same real response as hitting api-gateway directly. Two ports collided
with an unrelated project's processes during verification (not a ShopSphere issue) —
resolved by stopping those processes. See `docs/adr/0028` for what shipped.
**Concepts:** Standalone bootstrap (`bootstrapApplication`), functional HTTP
interceptors, environment-based configuration, Angular Material theming, a global
error/notification surface.
**Concrete work:**
- `ng new shopsphere-ui` (standalone, routing, SCSS), Angular Material schematic added.
- `app.config.ts`: `provideRouter`, `provideHttpClient(withInterceptors([...]))`,
  `provideAnimationsAsync`.
- Two functional interceptors: one prefixes every request with the gateway base URL
  from `environment.ts` (no service ever hardcodes `localhost:8081`), one normalizes
  every error response into a single `ApiError` shape (message + a category:
  `business` / `infrastructure` / `unknown`) — this taxonomy is what F4's Saga-status
  screen leans on to tell a 422 business decline apart from a 502/503/429
  infrastructure failure, per `README.md`'s own documented distinction ("a business
  decline is a normal 200 response... only genuine infrastructure failures are
  errors").
- App shell: Material toolbar + side nav (Catalog / Cart / Orders / Admin), a global
  `NotificationService` wrapping `MatSnackBar` that the error interceptor calls into.
- `docs/adr/0028-frontend-state-management.md`: signals-over-NgRx decision (see §1).
**Senior assessment:** does every HTTP call in the app go through the same interceptor
chain (no service reaching for `HttpClient` with a raw absolute URL)? Does a 429 from
inventory-service and a 422 from order-service surface as visibly *different* things
to the user, not one generic "something went wrong" toast?

### Phase F1 — Catalog Browse & Search
**Status: complete.** Built and verified live against real seeded products through the
dev-server proxy — category/price/in-stock filtering, keyset "load more", and
sku-detail lookup (including the 404 case) all confirmed against real HTTP responses.
One correction against the original plan text below, found by reading
catalog-service's actual `ProductController`/`ProductSpecifications` rather than
assuming: **there is no free-text search endpoint** — catalog-service only supports
exact-match `category`, inclusive `minPrice`/`maxPrice`, and `inStock`. The "search box"
described below is a debounced **category filter** field, not a substring search across
name/description; the RxJS composition (debounce + cancel-in-flight) is real either
way; a `docs/adr/0006-keyset-vs-offset-pagination.md`-style "add real full-text search"
would be a backend-scope follow-up, not something to fake client-side.
**Concepts:** Signals-based component state (`signal`/`computed`), `OnPush` change
detection everywhere, RxJS `debounceTime`/`distinctUntilChanged`/`switchMap` for
debounced filter changes, a functional route resolver (`ResolveFn`) for product detail,
consuming keyset (cursor-based) pagination from the client side.
**Concrete work:**
- `ProductService` (signals-backed): `products`/`hasMore`/`loading` as readonly
  signals, one writable `filters` signal (category/minPrice/maxPrice/inStock), piped
  through `toObservable` + `debounceTime(300)` + `distinctUntilChanged` + `switchMap`
  to the HTTP call, landed back via `.subscribe()` (not `toSignal`, since "load more"
  needs to *append* to the same signal rather than replace it — `toSignal` alone
  can't express that without extra state anyway, so the service holds the writable
  signal directly, per `docs/adr/0028`'s pattern).
- `/catalog` (grid + category/price/inStock filter controls + "load more" driven by
  `nextCursor`/`hasMore` from catalog-service's response) and `/catalog/:sku` (detail,
  loaded via a `ResolveFn` so the component never renders a half-loaded state; a failed
  lookup resolves to `null` and the component renders a "not found" state instead of
  breaking navigation).
**Senior assessment:** does typing quickly in the filter fields cancel the previous
in-flight request (`switchMap`), not race it? Does "load more" append rather than
replace, and stop once `hasMore` is false? Confirmed live against real data (3 seeded
products, `hasMore: false` correctly reported once all rows returned). The
cancel-in-flight claim specifically — no headless browser tool being available in this
environment to watch a real Network tab — is instead proven deterministically by
`product.service.spec.ts` (Jasmine/Karma, `HttpTestingController` + `fakeAsync`/`tick`):
one test asserts `TestRequest.cancelled` is `true` for a stale in-flight request once a
second filter change arrives, a second asserts debounceTime collapses several rapid
changes into exactly one HTTP call. Both were confirmed to actually exercise the claim,
not just look like they do — the cancellation test was verified to genuinely fail (with
the expected message) when `switchMap` was temporarily swapped for `mergeMap` and pass
again once reverted. Run with `cd shopsphere-ui && npx ng test --watch=false
--browsers=ChromeHeadless` (Chrome must be installed locally; Karma's default
`ChromeHeadless` launcher needs a real browser binary).

### Phase F2 — Cart
**Status: complete.** Built and verified live through the dev-server proxy: adding the
same sku twice genuinely merges (2 + 3 → 5, matching cart-service's own documented
semantics), a second sku adds independently, single-item removal and full clear (204,
then confirmed empty on re-`GET`) all behave exactly as cart-service specifies. One
addition beyond the plan text below, needed to make the page and its
"Senior assessment" bar actually testable: an **Add to Cart** control (quantity
stepper + button) was added to `ProductDetailComponent` (F1), since nothing else in
F0/F1 gave a user a way to add items through the UI itself. One correction against the
literal plan text: "quantity edit" ships as **+/- stepper buttons**, not a free-form
quantity field — cart-service has no "set absolute quantity" or "decrement by N"
endpoint, only add-quantity (merges) and remove-entire-line-item, so `CartService`'s
`decrementItem` is a genuine two-call compound operation (remove, then re-add the
reduced quantity) documented in `docs/adr/0029`. Also: cart-service's `CartResponse`
is only `{cartId, items: {productId: quantity}}` — no name/price — so `CartPageComponent`
composes `CartService` with F1's `ProductService.getBySku` (extracted as a reusable
method, also now used by the F1 detail-route resolver) to show product names/prices;
this cross-service composition happens in the component, not baked into `CartService`
itself, keeping "one focused service per concern" (docs/adr/0028) intact.
**Concepts:** A signals-based store service as the single source of truth, optimistic
UI updates with rollback on HTTP failure, a `computed` derivation for a nav-bar
item-count badge.
**Concrete work:**
- `CartService`: `cart`/`itemCount` as readonly signals. `addItem`/`removeItem`/
  `clearCart`/`decrementItem` each snapshot the prior state, update the signal
  optimistically, then reconcile with the server response or roll back to the exact
  prior snapshot on failure — see `docs/adr/0029-cart-optimistic-updates.md` for why,
  since cart-service's own merge semantics (README: "merges to 5, doesn't overwrite")
  mean a naive "just re-fetch" approach would flicker on every add.
- `/cart` page: a Material table of line items (name/price via `ProductService`,
  quantity +/- steppers, per-row remove), a grand total, and a clear-cart button; nav
  toolbar badge (`matBadge`) bound to `itemCount()`.
**Senior assessment:** if the add-item call fails, does the UI cleanly revert to the
prior state rather than showing a permanently-wrong count? Is the cart driven by one
signal-based service, with no component holding its own duplicate copy of cart state?
Proven deterministically (no headless browser available in this environment) by
`cart.service.spec.ts` (`HttpTestingController`): one test forces a failed `POST` and
asserts the optimistic addition is rolled back while an earlier, already-reconciled
item is untouched; another proves `decrementItem` rolls back to the *full* prior
snapshot (not just "undo the -1") when its second (re-add) call fails.

### Phase F3 — Pricing Quote Preview
**Status: complete.** Built and verified live against real pricing-service responses
through the dev-server proxy — a `NONE`/no-add-ons quote, a `PERCENTAGE 10% +
GIFT_WRAP + INSURANCE` quote (matching README's own documented example numbers exactly:
subtotal 39.98, discount 4.00, afterDiscount 35.98, total 44.96), and the `PERCENTAGE`
with a missing `discountValue` correctly rejected with a real 400. One addition beyond
the plan text below: since pricing-service needs real `unitPrice` per line item (it has
no product data of its own) and F2's cart only knows `{sku: quantity}`, the quote
preview operates on the current cart via a new shared `EnrichedCartService` (extracted
from `CartPageComponent`'s own enrichment logic once a second consumer needed the same
join) rather than a freestanding form disconnected from real data — genuinely embedding
this on `/cart` for now (F4 will host the same component on `/checkout`, not duplicate
it, once that route exists).
**Concepts:** Typed Reactive Forms, conditional cross-field validation, a debounced
live-recalculation pattern combining a form's `valueChanges` with the cart's signals
via RxJS `combineLatest`.
**Concrete work:**
- A typed `FormGroup` (`discountType`, `discountValue`, three boolean add-on
  controls) with `discountValueRequiredValidator` — a standalone, unit-tested pure
  function mirroring pricing-service's own rule exactly (`discountValue` required for
  `PERCENTAGE`/`FLAT_AMOUNT`, ignored for `NONE`/`BOGO`) — client-side validation as a
  UX nicety, never a substitute for the server's own check (proven still enforced
  server-side above).
- `PricingQuoteComponent`: `combineLatest([formValue$, cartLineItems$, cartResolved$])`
  → `debounceTime(300)` → filtered on form validity and all cart items having a
  resolved price → `switchMap` to `PricingService.quote()`, rendering subtotal/
  discount/afterDiscount/add-on lines/total.
- Embedded on `/cart` (via `CartPageComponent`), not yet on a dedicated checkout page —
  F4 builds that page and hosts this same component there.
**Senior assessment:** does the UI's validation rule track the backend's rule closely
enough that a user is never shown "valid" client-side and then rejected server-side for
the same input? Verified by construction, not just inspection — both the validator and
the request-building logic import the *same* `discountValueRequired()` function from
`pricing.model.ts`, so the two can't silently drift apart. A genuinely non-obvious
testing gotcha found while writing `pricing-quote.component.spec.ts`: a component-level
`effect()` (what `toObservable(this.enrichedCart.lineItems)` creates as a field
initializer) is only flushed by that component's own `fixture.detectChanges()`, **not**
by `TestBed.flushEffects()` alone — the latter only reaches root/service-scoped effects
(confirmed by instrumenting each source stream with `tap(console.warn)`: the plain RxJS
`formValue$` always emitted, the two `toObservable`-backed streams never did until
`detectChanges()` was added). Worth remembering for any future component that composes
signals from an injected service via `toObservable` in its own field initializers.

### Phase F4 — Checkout & Saga Status Tracking
**Status: complete.** Built and verified live end to end against the real, full Saga
stack (order-service, inventory-service, payment-service, shipping-service, the
3-broker Kafka cluster) through the dev-server proxy — all three Saga outcomes hit for
real, not simulated: (1) a happy-path checkout settled to `COMPLETED` within the first
poll; (2) the `100000.00` decline sentinel returned a real `422` with body
`{"error":"checkout saga failed for order ...: payment declined for amount
100000.00"}`; (3) a `SIMULATE-SHIPPING-FAILURE` customerId returned `PAYMENT_CHARGED`
synchronously, then settled to `CANCELLED` on the very next poll (retries + DLT +
compensation already resolved by then).
**Two real corrections found by testing against the actual backend, not assumed:**
1. Order-service's `SagaFailedException`/`PricingRejectedException` both return
   `Map.of("error", e.getMessage())` — the real decline reason lives under the key
   `"error"`, not `"message"`/`"reason"` as F0's interceptor originally checked for.
   Fixed `core/http/api-error.ts`'s `extractMessage` to also check `"error"` — without
   this, the `422` case above would have shown a generic fallback instead of the real
   Saga failure reason the plan's senior-assessment bar explicitly asks for.
2. `PricingRejectedException` is a **400**, not 422, and is exactly as
   business-decline-shaped as the 422 case ("nothing was reserved, nothing to
   compensate") — `categorizeStatus` now treats 400 as `business` too, after checking
   that every other 400 across this backend (catalog/cart/inventory's own validation
   failures) is the same client-input-shaped outcome, never an infrastructure failure.
**Concepts:** RxJS polling (`interval` + `switchMap` + `takeWhile`) for an
eventually-consistent async process, a functional route guard (`CanActivateFn`)
preventing direct navigation to an order-confirmation route without a just-created
order in state, distinguishing a synchronous business decline from an asynchronous
compensation outcome.
**Concrete work:**
- `/checkout` (`CheckoutComponent`): cart line items (via `EnrichedCartService`, F3) +
  an embedded `<app-pricing-quote>` (the *same* component F3 built, read via
  `@ViewChild` at submit time for the currently-selected discount/add-ons — not
  duplicated) + an "expedited" toggle → `POST /api/orders/checkout`.
  - A `business`-category error (400/422, per the corrected taxonomy above) is
    rendered **immediately**, inline, with the real backend-provided reason — not
    routed through the generic error toast.
  - A successful call returns `PAYMENT_CHARGED` and navigates to `/orders/:id` with
    router state `{ fromCheckout: true }`.
- `/orders/:id` (`OrderStatusComponent`): polls `GET /api/orders/{id}` every 1500ms via
  `interval` + `switchMap` + `takeWhile(status => !isTerminal(status), true)`, stopping
  the instant the order reaches `COMPLETED` or `CANCELLED` — proven, not assumed, by
  `order-status.component.spec.ts` (see below). `CANCELLED` is rendered with an
  explicit "payment was refunded" message, distinct from `COMPLETED` — same end state
  ("didn't get my order") as the checkout page's immediate decline, but a genuinely
  different cause, matching the distinction
  `docs/adr/0019-async-shipment-step-and-kafka-listener-error-handling.md` documents on
  the backend side.
  - `orderConfirmationGuard` (`CanActivateFn`) blocks direct URL entry / refresh /
    bookmark unless `Router.getCurrentNavigation()`'s state carries `fromCheckout:
    true` — exactly the "arrived via router navigation state from checkout" scope the
    plan called for; F5 will extend this with the localStorage known-orders list.
- `docs/adr/0030-saga-status-polling-ui.md`: why polling (simple, matches the backend's
  own eventually-consistent design) rather than WebSockets/SSE here, why `switchMap` at
  the route-param level specifically, and why a single failed poll (`catchError(() =>
  EMPTY)`) doesn't kill the whole loop.
**Senior assessment:** does the polling loop actually stop once the order reaches a
terminal state (no runaway interval left ticking in the background)? Proven
deterministically by `order-status.component.spec.ts` (`HttpTestingController` +
`fakeAsync`/`tick`) — three tests cover the `COMPLETED` path, the `CANCELLED`
(compensation) path, and a transient-poll-failure case, each asserting **zero** further
requests no matter how much additional virtual time elapses past the terminal state.
Verified the tests are real (not passing by construction) by temporarily deleting the
`takeWhile` call and confirming all three failed with the exact expected
"found N, expected 0" message before restoring it. Would a user looking at this screen
understand *why* their order failed without reading a log file? Yes — verified live
with the real Saga failure reason surfacing inline on the checkout page (correction
\#1 above) and the distinct "payment was refunded" message on a compensated order.

### Phase F5 — Order History (scoped to what the backend actually supports)
**Status: complete.** Built and verified live: `/orders` serves through the SPA shell,
and `GET /api/orders/{id}` for two real order ids created during F4's own live
checkout runs (one `COMPLETED`, one `CANCELLED`) still resolve correctly through the
dev-server proxy — the exact call `OrderHistoryRowComponent` makes. F5 introduces no
new backend surface at all (deliberately — see below), so there is nothing further to
verify against a live service beyond confirming that reused endpoint still behaves;
the genuinely new logic here (localStorage read/write, the guard's extra branch,
`@defer`'s viewport trigger) is client-side-only and fully covered by deterministic
unit tests (see below) — unlike F1/F3/F4's polling/debounce timing claims, there's no
"can't observe this in a browser" gap to flag here, since none of this logic has a
timing subtlety a plain unit test can't already exercise directly.
**Concepts:** `@defer` for below-the-fold lazy rendering, client-side persistence as a
deliberate, documented workaround for a missing backend capability.
**Concrete work:**
- Because **no `GET /api/orders?customerId=...` endpoint exists**, this phase does not
  invent one. Instead: every successful checkout's `orderId` is appended to a
  `localStorage`-backed list keyed by the client's pseudo-`customerId` (see §2),
  via a new `OrderHistoryService`. `/orders` (`OrderHistoryComponent`) lists those ids
  (most recent first) and re-fetches each one's current status via the same
  `GET /api/orders/{id}` F4 already uses — one `OrderHistoryRowComponent` per id,
  each deferred with `@defer (on viewport)` so a long history doesn't fire a burst of
  simultaneous requests on page load; only rows actually scrolled into view fetch.
- `orderConfirmationGuard` (F4) is extended with a second branch: navigation to
  `/orders/:id` is now also allowed when the id is already in
  `OrderHistoryService`'s known-orders list (not only when router state carries
  `fromCheckout: true`) — e.g. clicking through from `/orders` itself, or revisiting a
  link to an order this browser genuinely placed before.
- Explicitly documented as a client-side-only, single-browser view, **stated plainly
  in the page itself** (not just a code comment) — clearing site data loses the list,
  and it shows nothing from before this feature existed or from a different
  browser/device. If a real "my orders" feature is ever wanted, the correct fix is a
  backend endpoint (`order-service` already has `customerId` on every order row),
  tracked as a follow-up, not solved by over-engineering the frontend around a gap
  that isn't the frontend's to close.
**Senior assessment:** is the localStorage-based limitation stated plainly in the UI
itself (not just in a code comment), so a user doesn't mistake it for a real order
history? Yes — `OrderHistoryComponent`'s template renders the disclaimer as visible
page content, not a tooltip or a comment. Proven, not just written: `order-history.service.spec.ts`
(4 tests) covers the localStorage round-trip (including "a fresh instance reads the
same persisted list," simulating a page reload) and the move-to-front-on-re-add
dedupe behavior; `order-confirmation.guard.spec.ts`'s new third test (and the other
two, updated to supply a real route snapshot) proves the guard's new branch —
confirmed to actually depend on it, not pass by construction, by temporarily
short-circuiting the check to `false` and watching that specific test fail before
restoring it.

### Phase F6 — Admin: Inventory Management
**Status: complete.** Built and verified live against real inventory-service through
the dev-server proxy — create, look-up, decrement, release, and the 404 case all
confirmed against real HTTP responses (a fresh SKU created with 100 initial units,
decremented to 97, released back to 100). **One honest limitation:** the 429
admission-gate rejection itself (`SkuAdmissionGate`, backend `docs/adr/0010`) could
not be reliably reproduced live via shell-spawned `curl` processes in this
environment — up to 100 concurrent `curl` invocations against one SKU all resolved
within the gate's 200ms window and returned `200`/`409`, never `429`. Each `curl` call
is a fresh OS process with its own startup overhead, which naturally staggers actual
arrival at the server — unlike the backend's own dedicated concurrency tests (real
Java threads, no such staggering), which already proved the 429 path is real (see
`InventoryControllerConcurrencyTest`/`docs/adr/0010` on the backend). Rather than
force an unreliable reproduction, the frontend's specific handling of a 429 is instead
proven deterministically by `admin-inventory.component.spec.ts` (mocking the exact
429 response `SkuAdmissionGate` produces), with the same rigor as every other
timing-sensitive claim in this plan: confirmed to actually depend on the status-code
check by temporarily changing it to an unreachable value and watching the test fail
before restoring it.
**Concepts:** A lazy-loaded feature area behind a client-side-only route guard,
reactive forms for create/decrement/release, explicit UX handling of a domain-specific
`429` (not a generic retry-blindly pattern).
**Concrete work:**
- `/admin` lazy-loaded (`loadChildren`) behind a trivial `CanActivateFn`
  (`adminModeGuard`) reading an "admin mode" toggle in a signal-backed
  `AdminModeService` (persisted in `sessionStorage`, flipped by a `mat-slide-toggle`
  in the toolbar) — again, explicitly **not** security, just a way to keep
  operational screens out of the default nav. The sidenav's "Admin" link itself only
  renders once the toggle is on, rather than sitting there disabled — clicking through
  when it's off would otherwise just bounce back to `/`, which is confusing UX for no
  benefit. Stated plainly in `docs/adr/0031-admin-area-route-gating.md`.
- `/admin/inventory` (`AdminInventoryComponent`): search by SKU, create item,
  decrement, release — decrement's `429` is caught and rendered as "high contention on
  this SKU right now — try again" with a manual retry button (`retryDecrement()`,
  re-issuing the identical call), not folded into the generic
  infrastructure-category toast, since it's an expected, documented, non-error outcome
  (`docs/adr/0010-sku-admission-gate.md`) rather than a failure. The check is on the
  exact status code (`apiError.status === 429`), not the broader `infrastructure`
  category, so a genuine `502`/`503` outage on the same endpoint doesn't get
  mislabeled as "high contention."
**Senior assessment:** would a user (or reviewer) reading the 429 case in the UI
understand it's a deliberate load-shedding signal, not a bug? Yes — the inline message
names the mechanism (`SkuAdmissionGate`) and states plainly that it's expected under
load, distinct in both wording and visual treatment (a warning-colored inline panel
with its own retry button) from the generic error snackbar.

### Phase F7 — Admin: Bulk Import & Batch Operations
**Status: complete.** Built and verified live against real bulk-import-service and
batch-service through the dev-server proxy: a real 2-row CSV uploaded and imported
(`{"rowsRead":2,"rowsImported":2,"rowsSkipped":0,...}`), the staged-products table
populated with the exact rows just imported; all four batch endpoints exercised —
`run`, `run-partitioned`, and `price-update/run` each returning a real
`JobRunSummary` (`COMPLETED`), and — the specific claim this phase's senior-assessment
bar cares about — re-running settlement for the *same* date produced a genuine `409`
(`{"status":409,"error":"Conflict",...}`), confirming the exact status code
`AdminBatchComponent`'s conflict handling checks for.
**One correction against the plan text below, found by reading `BatchController`
directly rather than assumed:** there is no per-call "suffix" parameter the REST
endpoints accept — `runSettlement`/`runPartitionedSettlement` take only a `date` query
param; the partitioned/plain distinction is hardcoded server-side (`null` vs.
`"partitioned"` as `SettlementJobParameters.forDate`'s second argument), not something
the client can vary per call. The actual "uniquing" mechanism, matching this project's
own established Postman-collection convention (`docs/adr/0026`'s note that Postman
already generates "a fresh random date" per run), is generating a genuinely fresh
*date value* client-side (`generateFreshSettlementDate()` — a random date within
roughly the past ~3 years), not a literal date+suffix string.
**A second correction found while implementing, applied retroactively:** 409 (used
uniformly across this backend — catalog/inventory's "already exists," inventory's
"insufficient stock," and now batch's `JobInstanceAlreadyCompleteException`/
`JobExecutionAlreadyRunningException`) was still categorized `unknown` in the shared
error taxonomy from Phase F0, contradicting an F6 code comment that had already
(incorrectly) assumed it was `business`. Fixed `categorizeStatus` to include 409
alongside 400/422 — confirmed no existing test depended on the old categorization
before changing it.
**Concepts:** Real file upload via `FormData` + `HttpClient`'s event stream
(`reportProgress: true`, `HttpEventType.UploadProgress`) for a genuine progress bar
(not a promise-only `.subscribe()` that only reports done/fail), a simple
job-trigger-and-poll admin dashboard.
**Concrete work:**
- `/admin/bulk-import` (`BulkImportAdminComponent`): a file picker (CSV) posting to
  `POST /api/bulk-import/products` with a Material `mat-progress-bar` bound to real
  `HttpEventType.UploadProgress` events, plus a table of
  `GET /api/bulk-import/staged-products` refreshed after a successful upload.
- `/admin/batch` (`AdminBatchComponent`): buttons + a date field triggering
  `POST /api/batch/settlement/run` / `run-partitioned` / `price-update/run`, and a
  results table from `GET /api/batch/settlement/{date}`. A fresh date is generated by
  default (and via an explicit "Generate a fresh date" button) rather than defaulting
  to today's date, which would otherwise nearly guarantee a collision across repeated
  demo runs.
**Senior assessment:** does the progress bar reflect genuine upload progress (verified
by uploading a real file and watching it move incrementally via real progress
events), not a fake animated placeholder? Proven deterministically by
`bulk-import-admin.component.spec.ts` — asserts `HttpRequest.reportProgress` is `true`
and that the component's progress signal tracks two distinct real
`HttpEventType.UploadProgress` events (25% then 75%), confirmed to genuinely depend
on that event type by temporarily breaking the check and watching the test fail
before restoring it. Would a user hitting the documented `JobInstanceAlreadyCompleteException`
wall understand why, without reading a log? Yes — `admin-batch.component.spec.ts`
proves the 409 case renders the specific "already ran... try a different date"
message (same rigor: confirmed to depend on the exact status code), and this was also
triggered for real against the live backend by deliberately re-running the same date
twice.

### Phase F8 — Notifications Observability
**Status: complete.** Built and verified live — the real choreography proof this
phase exists for: a fresh checkout was placed (order 1382) with notification-service
never told about it directly, and its confirmation notification appeared in
`GET /api/notifications/recent`'s response a few seconds later purely because
order-service published to Kafka and notification-service's own consumer reacted —
the only call this verification ever made against notification-service itself was
the same read-only `GET` the UI already polls with. The marketing blast was also
triggered for real with both executors, producing genuinely different measured
elapsed times (`110ms` virtual vs `464ms` platform for 1000 subscribers this run),
consistent with `docs/adr/0022`'s documented speedup — the exact numbers vary run to
run (they're real timings, not fixtures), but the direction is always the same.
**Concepts:** A read-only polling feed that reinforces — rather than breaks — the
backend's choreography design.
**Concrete work:**
- `/admin/notifications` (`AdminNotificationsComponent`): `GET /api/notifications/recent`
  polled every 3s via `interval` + `startWith(0)` + `switchMap` (no `takeWhile` here,
  unlike F4's polling — this feed has no terminal state, it polls for as long as the
  page is open, and `toSignal`'s automatic `DestroyRef`-based unsubscribe is what
  stops it, not a stream-level condition), plus a "Trigger marketing blast" form
  (`POST /api/notifications/marketing-blast`) showing the real `elapsedMillis` from
  the response.
- Deliberately **no** "send order confirmation" button here — that path is only ever
  triggered by order-service's Kafka event, by design
  (`docs/adr/0023-choreography-for-notification-service.md`). This screen exists to
  *observe* choreography happening, not to let the UI pretend it's the one driving it;
  the component's own class-level doc comment states this explicitly as a constraint
  on any future change to the file, not just a note about the current one.
**Senior assessment:** does this screen ever call anything that should only ever be
Kafka-triggered? (It shouldn't — that's the point.) Verified two ways: by inspection
(the component has exactly two HTTP call sites, matching the two endpoints above, no
more), and by test — `admin-notifications.component.spec.ts`'s `httpMock.verify()` in
every test's `afterEach` would fail on any unexpected request, which is exactly what
would happen if a future edit added a call to something Kafka-should-trigger. Does
the polling loop actually stop once the component is destroyed (no runaway interval,
mirroring F4's same concern for a never-terminating feed rather than a
terminal-state one)? Proven deterministically, confirmed to genuinely depend on
`toSignal`'s automatic cleanup by temporarily passing `manualCleanup: true` and
watching the destroy-stops-polling test fail (along with, revealingly, the other two
tests — a reminder that this component's tests share one real HTTP-backed polling
subscription per instance, not an isolated mock) before restoring it.

### Phase F9 — Cross-cutting hardening
Mirrors the backend's Phase 11 — artifacts about the frontend, not a new screen.
**Concrete work:**
- Unit tests (Jasmine/Karma) for every signals-based service (`CartService`,
  `ProductService`, the polling logic in F4) — these are the correctness claims worth
  actually proving, same spirit as the backend's `*ConcurrencyTest` classes proving a
  claim with exact numbers rather than "it seems to work."
- One Playwright E2E smoke test covering the golden path end-to-end against the real
  running stack: browse catalog → add to cart → get a pricing quote → checkout → poll
  to a terminal order status.
- An accessibility pass (Material handles most of this by default — verify focus
  management on route change and form-field label associations weren't accidentally
  broken).
- `docs/adr/0032-frontend-error-taxonomy.md`: the single write-up of the
  business/infrastructure/unknown error taxonomy F0 introduced and every later phase
  leaned on — the frontend's equivalent of the backend's
  "business decline vs infrastructure failure" distinction, stated once, referenced
  everywhere.
**Senior assessment:** could a new contributor read this ADR set and understand *why*
the frontend is shaped the way it is, the same way the backend's ADR set already does?

---

## 5. Concept → phase traceability

| Frontend concept | Landed in phase |
|---|---|
| Standalone bootstrap, no NgModules | F0 |
| Functional HTTP interceptors | F0 |
| Global error taxonomy (business/infrastructure/unknown) | F0, F9 |
| Signals (`signal`/`computed`/`effect`) as app state | F1, F2, F4 |
| RxJS composition (`debounceTime`, `switchMap`, `combineLatest`, `interval`+`takeWhile`) | F1, F2, F4 |
| Functional route resolvers (`ResolveFn`) | F1 |
| Keyset/cursor pagination (client-side consumption) | F1 |
| Optimistic UI + rollback | F2 |
| Typed Reactive Forms + conditional validation | F3 |
| Async/eventually-consistent status polling | F4 |
| Functional route guards (`CanActivateFn`) | F4, F6 |
| `@defer` deferred rendering | F5 |
| Documented client-side workaround for a missing backend capability | F5 |
| Lazy-loaded feature areas (`loadChildren`) | F6 |
| Domain-specific (non-generic) error handling (429 admission gate) | F6 |
| File upload with real progress events | F7 |
| Read-only observability of a choreography-driven backend | F8 |
| Unit tests for signals-based services | F9 |
| E2E smoke test (Playwright) | F9 |

---

## 6. Repo layout (target, once built)

```
shopsphere-ui/
  angular.json
  package.json
  proxy.conf.json                 dev-server proxy → api-gateway :8081
  src/
    environments/
    app/
      app.config.ts                providers: router, http, animations
      core/
        interceptors/               base-url + error-normalization interceptors
        services/                   NotificationService (MatSnackBar wrapper)
        guards/                     admin-mode guard, order-confirmation guard
      shared/                       reusable Material-based UI pieces
      catalog/                      F1
      cart/                         F2
      pricing/                      F3 (embedded into checkout)
      checkout/                     F4
      orders/                       F4 detail + F5 history
      admin/
        inventory/                  F6
        bulk-import/                F7
        batch/                      F7
        notifications/              F8
  e2e/                              Playwright golden-path test, F9
```

---

## 7. How to work this plan

1. Build phases top to bottom — F2 (Cart) needs F1's product data; F3 (Pricing) and
   F4 (Checkout) need F2's cart; F5 needs F4's order-detail view already built; F6-F8
   (admin) have no dependency on F1-F5 and could be reordered earlier if there's a
   reason to demo the admin/operational side first.
2. Write each phase's ADR *before* writing its code, same discipline as the backend
   plan.
3. Each phase's "senior assessment" line is the definition of done — verified by
   actually running the UI against the real, live backend stack (per `README.md §5`),
   not just "it compiles and the unit tests pass."
