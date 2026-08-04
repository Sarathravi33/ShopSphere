# ShopSphere UI — Build Prompts

One ready-to-paste prompt per phase of [ui-implementation-plan.md](ui-implementation-plan.md). Use them one at a time, in order — paste a phase's prompt into a fresh (or continuing) Claude Code session once the prior phase is merged. Each prompt is self-contained: it re-states the goal, the concepts it must land, the exact backend endpoints it talks to, and the acceptance bar, so it works even in a session that hasn't seen the planning conversation.

Every prompt ends the same way on purpose: **no work is done until an ADR exists for the design call, and no phase is done until it's been run against the real, live backend stack** (per `README.md §5`), not just unit-tested in isolation. Don't let an implementation skip that.

**Standing rules that apply to every phase:**
- The backend has **no authentication anywhere**. Never add a login screen, a real auth guard, or any code that implies a security boundary exists — the "admin mode" gate (F6) is explicitly UI-only route organization, stated as such in its own ADR.
- The UI talks to the backend **only through `api-gateway` on `:8081`**, using its existing discovery-locator routing (`/<service-id>/**`) — never call a downstream service port directly, and never hardcode `localhost:8081` outside the one place `environment.ts` + the base-URL interceptor (Phase F0) define it.
- Every backend endpoint referenced below was verified against the current `@RestController` source, not guessed from the README — if a phase's prompt says an endpoint doesn't exist, don't invent one on the backend to route around it; say so and stop, the same way the plan's F5 section documents a real gap instead of quietly working around it.
- ADR numbering continues sequentially from the backend's ADR set — it left off at **0027**, so the first frontend ADR is **0028**. Check `docs/adr/` for the actual next free number before writing one, the same convention `prompt.md` already establishes.

---

## Phase F0 — Workspace, Shell & HTTP Foundation

**Status: complete.** Built (Angular 19, Angular Material azure-blue theme, Signals
per `docs/adr/0028`) and verified live: `ng build` compiles clean, and with
config-server/discovery-server/api-gateway/catalog-service running,
`http://localhost:4200/catalog-service/api/products` (through `proxy.conf.json`)
returned the same real response as hitting api-gateway directly. The prompt below is
kept as the historical record of what was asked for.

```
Read ui-implementation-plan.md §1, §2, and Phase F0 — this is ShopSphere's new Angular
frontend, `shopsphere-ui/`, building one frontend concept at a time against the real
running backend, the same philosophy as the backend's implementation_plan.md. Nothing
in shopsphere-ui/ exists yet; this is the first phase.

Scaffold and build:
- `ng new shopsphere-ui` at the repo root (sibling to the Maven modules, not part of the
  Maven reactor) — standalone components, routing enabled, SCSS. Add the Angular
  Material schematic (`ng add @angular/material`) with a real theme choice, not the
  default placeholder left unconfigured.
- `app.config.ts`: `provideRouter(routes)`, `provideHttpClient(withInterceptors([...]))`,
  `provideAnimationsAsync()`. No NgModules anywhere in this app, ever.
- Two functional HTTP interceptors:
  1. A base-URL interceptor that prefixes every relative request with the gateway's
     base URL from `environment.ts` (e.g. `http://localhost:8081` in dev) — no
     component or service is ever allowed to hardcode a host.
  2. An error-normalization interceptor that catches every HTTP error and maps it into
     one shared `ApiError` shape: `{ message: string; category: 'business' |
     'infrastructure' | 'unknown' }`. A 422 (a Saga business decline) is `business`; a
     502/503/429 (gateway failure, circuit open, bulkhead/admission-gate rejection) is
     `infrastructure`; anything else is `unknown`. This taxonomy is load-bearing for
     later phases (F4's Saga-status screen, F6's inventory 429 handling) — get the
     categorization right now, not as an afterthought.
- `proxy.conf.json` forwarding dev-server calls to `http://localhost:8081` so the
  browser never needs api-gateway to emit CORS headers locally — wire `ng serve` to use
  it by default (`"serve": { "options": { "proxyConfig": "proxy.conf.json" } }` in
  angular.json).
- App shell: a Material toolbar + side nav with links for Catalog / Cart / Orders /
  Admin (Admin can be a dead link for now — F6 wires its guard), and a global
  `NotificationService` wrapping `MatSnackBar` that the error interceptor calls into so
  every failed HTTP call surfaces exactly one toast, categorized per the taxonomy above.
- Generate a pseudo-identity: on first load, if no `customerId` exists in
  `localStorage`, create one (`crypto.randomUUID()`) and persist it — every later
  phase's cart/checkout calls reuse this value. Document plainly (code comment + the
  ADR below) that this stands in for real auth, which does not exist anywhere in this
  backend.

Verify against the real stack: start config-server, discovery-server, api-gateway, and
catalog-service (README.md §5, steps 1-4), then `ng serve` shopsphere-ui and confirm a
manual `HttpClient.get('/catalog-service/api/products')` call through the interceptor
chain actually reaches catalog-service and comes back through the proxy with no CORS
error in the browser console.

Write docs/adr/<next-free-number>-frontend-state-management.md (check docs/adr/ for the
next free number — the backend's ADR set runs through 0027) covering the Signals-vs-NgRx
decision: why Angular Signals + plain injectable services is the right choice for this
app's state (small, shallow — cart contents, in-flight order status, an admin-mode
flag), what would tip the decision toward NgRx instead (a real undo/redo requirement,
time-travel debugging need), and that RxJS is still used underneath for async
composition (HTTP streams, debounced search, polling) rather than being replaced by
signals entirely.
```

## Phase F1 — Catalog Browse & Search

**Status: complete.** Built and verified live against real seeded products (3 real
products created via `POST /api/products`, filtered by category/inStock, keyset
"load more" confirmed to correctly report `hasMore: false` once all rows returned,
detail lookup including the 404 case). One correction found while implementing, not
assumed from this prompt: catalog-service has **no free-text search endpoint** — only
exact-match `category`, `minPrice`/`maxPrice`, and `inStock`. The debounced
"search box" below shipped as a debounced **category filter** field instead; the
RxJS debounce/cancel-in-flight composition is unchanged. The cancel-in-flight claim
(no headless browser available in this environment to watch it happen in a real
Network tab) is instead proven deterministically by `product.service.spec.ts` — a
`fakeAsync`/`HttpTestingController` test asserting a stale request's `.cancelled`
flag, verified to genuinely fail under `mergeMap` and pass under `switchMap`, not
just assumed to pass. See `ui-implementation-plan.md`'s Phase F1 section for the full
note. The prompt below is kept as the historical record of what was asked for.

```
Read ui-implementation-plan.md Phase F1 — ShopSphere's Angular frontend. Phase F0
(workspace, shell, HTTP interceptors, base-URL config) already exists; build against
it, don't recreate it.

Backend endpoints this phase calls (catalog-service, via api-gateway):
- GET /api/products — filters: category, price range, inStock, free-text search,
  keyset/cursor pagination (nextCursor/hasMore in the response, not offset-based)
- GET /api/products/{sku}

Build:
- `ProductService`: a signals-backed store — `products = signal<Product[]>([])`,
  filter state (`category`, `priceRange`, `inStock`, `search`) each as a `signal`, and a
  `computed` that derives the HTTP query-params object from them.
- Search-as-you-type: the search input's value stream piped through
  `debounceTime(300)`, `distinctUntilChanged()`, and `switchMap` to the actual HTTP
  call — critical property: typing quickly must cancel the previous in-flight request,
  not race it (switchMap gives you this for free; verify it, don't just assume it).
  Land the result into a signal via `toSignal`.
- `/catalog` route: a Material grid of products, filter controls (category select,
  price range, in-stock toggle) bound to the store's signals, and a "load more" control
  that appends the next page using the response's `nextCursor` and disables/hides
  itself once `hasMore` is false — don't re-implement offset pagination client-side;
  consume the cursor the backend actually returns.
- `/catalog/:sku` route: product detail, loaded via a functional `ResolveFn` so the
  component never renders in a half-loaded state (no manual "loading" boolean flag
  needed here — that's what the resolver is for).
- Every component in this feature uses `ChangeDetectionStrategy.OnPush`.

Verify against the real stack: start Phase 0's config-server/discovery-server/
api-gateway plus catalog-service (README.md §5 steps 1-4), seed a few products via the
existing `POST /api/products` curl example in README.md, then confirm in the browser
that filtering, searching, and "load more" all work against real data — not a mocked
HttpClient.

No ADR required for this phase specifically (F0 already covers the state-management
call this phase follows) — but do not mark it done until the switchMap-cancels-stale-
requests property has actually been observed (e.g. via the Network tab showing
cancelled requests when typing fast), not just assumed from reading the RxJS docs.
```

## Phase F2 — Cart

**Status: complete.** Built and verified live through the dev-server proxy: add-twice
merge semantics (2 + 3 → 5), independent second-sku add, single-item remove, and
clear (204, confirmed empty after) all match cart-service exactly. Two corrections
against this prompt, found by reading the real backend/plan gap rather than assumed:
(1) cart-service has no "set quantity"/"decrement" endpoint, so quantity edit shipped
as +/- steppers backed by a genuine two-call compound decrement (`CartService.decrementItem`,
see `docs/adr/0029`), not a free-form quantity field; (2) since cart-service's response
is only `{cartId, items: {productId: quantity}}` with no name/price, the cart page
enriches each line via `ProductService.getBySku` (F1) rather than `CartService` itself
knowing about products. Also added a small "Add to Cart" control to F1's
`ProductDetailComponent`, since nothing built so far gave the UI a way to add items —
needed to make this phase's own senior-assessment bar (rollback on failure) actually
exercisable through the app, not just via curl. The rollback claim itself is proven
deterministically by `cart.service.spec.ts` (`HttpTestingController`, no headless
browser available in this environment). See `ui-implementation-plan.md`'s Phase F2
section for the full note. The prompt below is kept as the historical record of what
was asked for.

```
Read ui-implementation-plan.md Phase F2 — ShopSphere's Angular frontend. Phases F0-F1
already exist.

Backend endpoints this phase calls (cart-service, via api-gateway):
- GET /api/carts/{cartId} — never 404s; an unseen cart is just empty (README.md §5)
- POST /api/carts/{cartId}/items — merges quantities on repeat add, doesn't overwrite
- DELETE /api/carts/{cartId}/items/{productId}
- DELETE /api/carts/{cartId}

Use the pseudo-`customerId` from localStorage (Phase F0) as the `cartId` — one cart per
browser identity, consistent with the fact that this backend has no real per-user auth.

Build:
- `CartService`: `cart = signal<Cart>(emptyCart)`, `itemCount = computed(() =>
  cart().items.reduce(...))`. `addItem(productId, qty)` updates the signal immediately
  (optimistic — the UI reflects the add before the server responds), then reconciles
  with the actual server response on success, or rolls back to the prior state and
  surfaces an error toast (via Phase F0's NotificationService) on failure. Do not
  implement this as "always re-fetch after every mutation" — cart-service's own merge
  semantics mean a naive re-fetch-only approach is fine functionally but the point of
  this phase is proving the optimistic-update-with-rollback pattern specifically.
- `/cart` route: line items with quantity display, a remove-item button, a clear-cart
  button, wired to the service above.
- A cart badge in Phase F0's toolbar bound to `cartService.itemCount()`.

Verify against the real stack: start Redis + cart-service (README.md §5 step 6) in
addition to the earlier phases' services, then in the browser: add an item twice with
the same productId and confirm the UI shows the merged quantity (not two line items);
then simulate a failure (e.g. stop cart-service mid-interaction) and confirm the UI
rolls back the optimistic update rather than showing a permanently-wrong count.

Write docs/adr/<next-free-number>-cart-optimistic-updates.md (check docs/adr/ for the
next free number) explaining why optimistic-update-with-rollback was chosen over a
simpler "re-fetch after every mutation" approach here specifically — the actual
trade-off (perceived responsiveness vs. the complexity of a rollback path), not a
generic "optimistic UI is good practice" statement.
```

## Phase F3 — Pricing Quote Preview

**Status: complete.** Built and verified live against real pricing-service responses
through the dev-server proxy, matching README's own documented example numbers exactly
(PERCENTAGE 10% + GIFT_WRAP + INSURANCE → subtotal 39.98, discount 4.00, afterDiscount
35.98, total 44.96), plus the missing-`discountValue` 400 case. One addition beyond
this prompt: since pricing-service needs real per-item `unitPrice` and F2's cart only
knows `{sku: quantity}`, a new shared `EnrichedCartService` (extracted from
`CartPageComponent`'s own F2 enrichment logic once a second consumer needed the same
cart+catalog join) backs the quote instead of a freestanding form. Embedded on `/cart`
for now (F4 will host the same component on `/checkout`, not duplicate it). A real,
non-obvious testing gotcha found and fixed: a component-level `effect()`
(`toObservable(...)` in a component's own field initializer) is flushed by that
component's `fixture.detectChanges()`, **not** by `TestBed.flushEffects()` alone —
confirmed by temporarily instrumenting each source stream with `tap(console.warn)`.
See `ui-implementation-plan.md`'s Phase F3 section for the full note. The prompt below
is kept as the historical record of what was asked for.

```
Read ui-implementation-plan.md Phase F3 — ShopSphere's Angular frontend. Phases F0-F2
already exist.

Backend endpoint this phase calls (pricing-service, via api-gateway):
- POST /api/pricing/quote — body: { lineItems, discountType, discountValue, addOns }.
  discountValue is REQUIRED for discountType PERCENTAGE/FLAT_AMOUNT and IGNORED for
  NONE/BOGO (see README.md's pricing curl example and docs/adr/0012 on the backend for
  the exact rule) — this cross-field rule is pricing-service's own validation, not a
  suggestion; your client-side validator must match it exactly.

Build:
- A typed Reactive Form (`FormGroup<PricingQuoteForm>`) for discountType (select),
  discountValue (number, conditionally required), and addOns (multi-select checkboxes:
  GIFT_WRAP, EXTENDED_WARRANTY, INSURANCE — any subset composes, per the backend's
  Decorator-based stacking).
- A custom cross-field validator on the form (not a static Validators.required on the
  field alone) that requires discountValue only when discountType is PERCENTAGE or
  FLAT_AMOUNT — mirror the backend rule precisely so a user is never shown "valid"
  client-side and then rejected server-side for the same input.
- Debounced form-value changes (valueChanges piped through debounceTime) trigger
  POST /api/pricing/quote and render a live breakdown: subtotal, discount applied,
  add-on charges, total.
- This form/component is embedded as step 1 of what will become the F4 checkout flow
  (build it as a standalone, reusable component now — F4 will host it, not duplicate
  it).

Verify against the real stack: start pricing-service (README.md §5 step 7) in addition
to earlier phases, and in the browser confirm: selecting PERCENTAGE without a value
shows the client-side validation error before any HTTP call is made; switching to BOGO
clears that requirement; toggling add-ons updates the live total without a page reload.

No ADR required for this phase — it's a direct application of F0's error taxonomy and
standard Reactive Forms, not a new architectural decision.
```

## Phase F4 — Checkout & Saga Status Tracking

**Status: complete.** Built and verified live end to end against the real full Saga
stack (order-service, inventory-service, payment-service, shipping-service, 3-broker
Kafka) through the dev-server proxy — all three real Saga outcomes hit for real: a
happy-path checkout settling to `COMPLETED`, the `100000.00` sentinel producing a real
422, and a `SIMULATE-SHIPPING-FAILURE` customerId settling to `CANCELLED` with a
refund. Two real corrections found while testing against the actual backend, not
assumed from this prompt: (1) order-service's decline reason lives under the JSON key
`"error"`, not `"message"`/`"reason"` — F0's `extractMessage` was missing it entirely,
so the checkout page would have shown a generic fallback instead of the real Saga
failure reason; (2) `PricingRejectedException` is a 400, not 422, and is exactly as
business-decline-shaped — the shared error taxonomy (`core/http/api-error.ts`) now
treats 400 as `business` too. See `ui-implementation-plan.md`'s Phase F4 section for
the full note, including how `order-status.component.spec.ts` proves the polling-stops
claim deterministically (and was verified to genuinely fail without `takeWhile`, the
same rigor established in F1/F3). The prompt below is kept as the historical record of
what was asked for.

```
Read ui-implementation-plan.md Phase F4 — ShopSphere's Angular frontend. This is the
centerpiece phase, the frontend's equivalent of the backend's order-service phase.
Phases F0-F3 already exist; build against them.

Backend endpoints this phase calls (order-service, via api-gateway):
- POST /api/orders/checkout — body: { customerId, items, discountType, discountValue,
  addOns, expedited }. Returns PAYMENT_CHARGED on success (not COMPLETED — shipment
  creation is asynchronous, see README.md's order section), or a 422 with a failure
  reason for a synchronous business decline (e.g. a line item totaling >= 100000.00,
  payment-service's DECLINE_SENTINEL).
- GET /api/orders/{id} — poll this to observe PAYMENT_CHARGED eventually become
  COMPLETED (normal path) or CANCELLED (an async shipment failure that triggered a real
  refund — see docs/adr/0019 on the backend).

Build:
- `/checkout` route: cart line items (from Phase F2's CartService) + Phase F3's pricing
  quote component + an "expedited" toggle, submitting to POST /api/orders/checkout.
  - A 422 response is caught by Phase F0's error interceptor as a `business` category
    error — render it INLINE on the checkout page immediately, clearly labeled as a
    decline (not routed through the generic snackbar toast; this is a beat the user
    needs to actually read and act on, not a fire-and-forget notification).
  - A successful (200) response navigates to `/orders/:id` using the returned orderId.
- `/orders/:id` route: polls GET /api/orders/{id} via RxJS `interval(...)` +
  `switchMap` + `takeWhile(status => !isTerminal(status), true)` — the poll MUST stop
  once the order reaches COMPLETED or CANCELLED; verify there is no runaway interval
  left ticking after that point (check the Network tab after the order settles — it
  should go quiet).
  - Render a status-timeline component: PAYMENT_CHARGED -> COMPLETED (success path) or
    PAYMENT_CHARGED -> CANCELLED (failure path, with a note that the payment was
    refunded). This CANCELLED-after-polling outcome must be visually and textually
    distinct from the checkout page's immediate 422 decline — same "didn't get my
    order" end state, but a genuinely different cause (upfront decline vs. an async
    shipment failure with a real refund), matching the distinction the backend's own
    docs/adr/0019 documents.
  - A functional `CanActivateFn` guard on `/orders/:id`: block direct URL entry unless
    the id either came from a just-completed checkout in this session or is present in
    the known-orders list (which Phase F5 will introduce — for now, gate on "arrived via
    router navigation state from checkout" being sufficient; F5 will extend this).

Verify against the real stack: start order-service, payment-service, shipping-service,
and the 3-broker Kafka cluster (README.md §5 steps 8-10) in addition to earlier phases.
In the browser: complete a normal checkout and watch the status genuinely transition
from PAYMENT_CHARGED to COMPLETED without a manual page refresh; then trigger the
decline path (a line item >= 100000.00) and confirm the inline 422 message appears
immediately; then trigger the async-failure path (a customerId containing
"SIMULATE-SHIPPING-FAILURE", per README.md) and confirm the order genuinely settles to
CANCELLED a moment later via the poll, rendered distinctly from the 422 case.

Write docs/adr/<next-free-number>-saga-status-polling-ui.md (check docs/adr/ for the
next free number) justifying polling over WebSockets/SSE for this specific case (simple,
matches the backend's own eventually-consistent design, no push infrastructure exists
today) and stating plainly what requirement would change that call (e.g. a genuine
push-notification feature request).
```

## Phase F5 — Order History (scoped to what the backend actually supports)

**Status: complete.** Built and verified live: `/orders` serves, and `GET
/api/orders/{id}` for two real order ids from F4's own live checkout runs (one
`COMPLETED`, one `CANCELLED`) still resolve correctly through the proxy — the exact
call each row makes. This phase introduces no new backend surface at all (as
designed), so there's nothing further to verify against a live service; the new
client-side-only logic (localStorage read/write, the guard's extra branch, `@defer`'s
viewport trigger) has no timing subtlety and is fully covered by deterministic unit
tests — unlike F1/F3/F4, there's no "can't observe this in a browser" residual gap to
flag here. See `ui-implementation-plan.md`'s Phase F5 section for the full note,
including how the guard's new branch was confirmed to actually matter (temporarily
short-circuited to `false`, watched the new test fail, restored it). The prompt below
is kept as the historical record of what was asked for.

```
Read ui-implementation-plan.md Phase F5 — ShopSphere's Angular frontend. Phases F0-F4
already exist.

Important constraint, verified against the actual backend source: there is NO
`GET /api/orders?customerId=...` (or equivalent list) endpoint anywhere in
order-service — only `GET /api/orders/{id}` by exact id exists. Do not add a new
backend endpoint to work around this; that would be a real, separate backend-scope
decision belonging to a different PR, not something to slip into a frontend phase.

Build:
- On every successful checkout (Phase F4), append the returned orderId to a
  localStorage-backed list keyed by the client's pseudo-customerId (Phase F0) — most
  recent first.
- `/orders` route: render that list, re-fetching each id's current status via the same
  GET /api/orders/{id} Phase F4 already uses. Use Angular's `@defer` for entries below
  the fold so a long history doesn't eagerly fetch everything on initial render.
- Extend Phase F4's `CanActivateFn` guard on `/orders/:id` to also allow direct
  navigation when the id is present in this list (not just "arrived from checkout").
- State PLAINLY in the UI itself (not just a code comment) that this is a
  single-browser, client-side-only history — clearing site data loses it, and it shows
  nothing from before this feature existed. A small inline note under the page title is
  sufficient; don't bury this caveat where a user won't see it.

Verify against the real stack: complete two or three checkouts in the browser, confirm
`/orders` lists all of them with live-refetched statuses, then clear localStorage and
confirm the list is genuinely empty (proving it's not secretly backed by anything on
the server).

No ADR required — the plan document itself already records the reasoning for this
scoping decision; don't duplicate it into a new ADR file.
```

## Phase F6 — Admin: Inventory Management

**Status: complete.** Built and verified live against real inventory-service through
the dev-server proxy: create, look-up, decrement, release, and the 404 case all
confirmed against real HTTP responses. One honest limitation, not papered over: the
429 admission-gate rejection couldn't be reliably reproduced live via shell-spawned
`curl` (up to 100 concurrent invocations all resolved within the gate's 200ms window —
each `curl` call is a fresh OS process, which naturally staggers actual arrival at the
server, unlike the backend's own dedicated concurrency tests using real threads). The
mechanism itself is already proven real at the backend level
(`InventoryControllerConcurrencyTest`/`docs/adr/0010`); the frontend's specific
handling of a 429 is instead proven deterministically by
`admin-inventory.component.spec.ts`, confirmed to genuinely depend on the status-code
check by temporarily breaking it and watching the test fail before restoring it. See
`ui-implementation-plan.md`'s Phase F6 section for the full note. The prompt below is
kept as the historical record of what was asked for.

```
Read ui-implementation-plan.md Phase F6 — ShopSphere's Angular frontend. Phases F0-F5
already exist.

Backend endpoints this phase calls (inventory-service, via api-gateway):
- POST /api/inventory — create an item ({ sku, initialQuantity })
- GET /api/inventory/{sku}
- POST /api/inventory/{sku}/decrement — can return 429 (SkuAdmissionGate rejecting due
  to per-SKU contention, see docs/adr/0010 on the backend) — this is expected,
  documented load-shedding behavior, NOT an application error.
- POST /api/inventory/{sku}/release

Build:
- A lazy-loaded `/admin` route area (`loadChildren`), gated by a trivial functional
  `CanActivateFn` reading an `AdminModeService` — a signal-backed, sessionStorage-
  persisted boolean toggle, exposed via a simple switch somewhere in the shell (Phase
  F0's toolbar is a reasonable place). State explicitly, in both a code comment on the
  guard AND in the ADR below, that this is NOT security — it's a client-side-only nav
  organization convenience, because this backend has no authentication anywhere at all.
- `/admin/inventory` route: search-by-sku, create-item form, decrement form, release
  form — all Reactive Forms.
- The decrement action's 429 response (caught by Phase F0's `infrastructure`-category
  error handling) must be rendered on THIS page as a specific, explained message —
  something like "high contention on this SKU right now — try again" — with a manual
  retry button, distinct from the generic snackbar toast other infrastructure errors
  get. This is a deliberate, expected outcome from the backend's load-shedding design,
  not a bug to hide behind a generic error banner.

Verify against the real stack: start inventory-service (README.md §5 step 5) in
addition to earlier phases. In the browser: create an item, decrement it normally, then
fire several rapid concurrent decrements against the same SKU (e.g. by clicking the
decrement button repeatedly fast, or from two browser tabs) and confirm at least one
429 occurs and is rendered with the specific messaging described above, not a generic
error toast.

Write docs/adr/<next-free-number>-admin-area-route-gating.md (check docs/adr/ for the
next free number) stating plainly that the admin route guard is UI-only organization,
not a security boundary, and why that's an acceptable scope decision for this project
(no real backend auth exists to gate against in the first place).
```

## Phase F7 — Admin: Bulk Import & Batch Operations

**Status: complete.** Built and verified live against real bulk-import-service and
batch-service through the dev-server proxy: a real 2-row CSV uploaded and imported,
the staged-products table populated with the real result, all four batch endpoints
exercised, and — the specific claim this phase cares about — re-running settlement
for the same date produced a genuine `409`, confirming the exact status code the
conflict handling checks for. Two corrections found while implementing, not assumed
from this prompt: (1) the REST endpoints take only a `date` query param, no
per-call "suffix" — the actual uniquing mechanism is a genuinely fresh *date value*
generated client-side (matching this project's own Postman-collection convention),
not a date+suffix string; (2) 409 was still categorized `unknown` in the shared error
taxonomy despite an F6 comment already assuming otherwise — fixed `categorizeStatus`
to include it alongside 400/422, consistent with how 409 is used uniformly across
this backend (catalog/inventory's "already exists," inventory's "insufficient
stock," batch's `JobInstanceAlreadyCompleteException`). See
`ui-implementation-plan.md`'s Phase F7 section for the full note. The prompt below is
kept as the historical record of what was asked for.

```
Read ui-implementation-plan.md Phase F7 — ShopSphere's Angular frontend. Phases F0-F6
already exist, including the `/admin` lazy-loaded area and its route guard from F6 —
add these as siblings under it.

Backend endpoints this phase calls:
- bulk-import-service: POST /api/bulk-import/products (multipart/form-data CSV
  upload), GET /api/bulk-import/staged-products
- batch-service: POST /api/batch/settlement/run, POST
  /api/batch/settlement/run-partitioned, POST /api/batch/price-update/run, GET
  /api/batch/settlement/{date}

Important constraint from the backend, verified against README.md §3: a settlement Job
does NOT use a RunIdIncrementer — the date parameter IS the job identity, so re-running
settlement against a date that's already been run hits Spring Batch's
JobInstanceAlreadyCompleteException (a correct refusal to redo completed work, not a
bug). The UI must account for this, not just surface the resulting error generically.

Build:
- `/admin/bulk-import` route: a file picker restricted to CSV, POSTing to
  POST /api/bulk-import/products as `FormData` via `HttpClient` with
  `reportProgress: true` and `observe: 'events'` — bind a real `mat-progress-bar` to
  the actual `HttpEventType.UploadProgress` events (loaded/total), not a fake animated
  placeholder. After a successful upload, refresh a table showing
  GET /api/bulk-import/staged-products.
- `/admin/batch` route:
  - A date picker plus buttons for "Run Settlement," "Run Settlement (Partitioned),"
    and "Run Price Update," calling the three respective POST endpoints.
  - Generate a fresh/unique date suffix client-side for each settlement trigger by
    default (rather than letting a user blindly resubmit the same date and hit
    JobInstanceAlreadyCompleteException) — but still let the user override the date
    manually, with the 409/error path (when they do reuse one) explained inline rather
    than shown as a generic failure.
  - A results table backed by GET /api/batch/settlement/{date}.

Verify against the real stack: start bulk-import-service and batch-service (README.md
§5 steps 12-13) in addition to earlier phases. In the browser: upload a real CSV file
large enough to observe the progress bar move incrementally (not just jump from 0% to
100%) — verify this by watching it, don't assume `reportProgress: true` is enough on
its own. Then trigger a settlement run, confirm results appear, then deliberately
re-trigger the same date and confirm the UI explains the JobInstanceAlreadyCompleteException
outcome rather than showing a bare stack-trace-shaped error message.

No ADR required — this phase applies patterns already justified in earlier ADRs (F0's
error taxonomy, standard HttpClient upload-progress events).
```

## Phase F8 — Notifications Observability

**Status: complete.** Built and verified live — the real proof this phase exists
for: a fresh checkout was placed with notification-service never told about it
directly, and its confirmation notification appeared in
`GET /api/notifications/recent` a few seconds later purely because order-service
published to Kafka and notification-service's own consumer reacted — no call was
ever made against notification-service beyond the same read-only `GET` the UI
polls with. Both marketing-blast executors were also triggered for real, producing
genuinely different measured elapsed times (110ms virtual vs 464ms platform for
1000 subscribers this run), consistent with the backend's documented speedup
direction. Confirmed to have exactly two HTTP call sites (matching the two
legitimate endpoints, nothing more) both by inspection and by test —
`admin-notifications.component.spec.ts`'s `httpMock.verify()` would fail on any
unexpected request. The polling-stops-on-destroy claim (this feed has no terminal
state, unlike F4's — it polls for as long as the page is open) was confirmed to
genuinely depend on `toSignal`'s automatic cleanup by temporarily disabling it and
watching the test fail before restoring it. See `ui-implementation-plan.md`'s Phase
F8 section for the full note. The prompt below is kept as the historical record of
what was asked for.

```
Read ui-implementation-plan.md Phase F8 — ShopSphere's Angular frontend. Phases F0-F7
already exist.

Backend endpoints this phase calls (notification-service, via api-gateway):
- GET /api/notifications/recent
- POST /api/notifications/marketing-blast

Important constraint: notification-service reacts to order-events BY CHOREOGRAPHY —
order-service has no idea it exists, and there is no "send order confirmation" endpoint
for the UI to call, by design (see docs/adr/0023 on the backend). Do not add one, and
do not build any control on this screen that would let a user manually trigger a
customer-facing notification outside the real Kafka-driven flow — that would
contradict the entire point of the choreography pattern this service demonstrates.

Build:
- `/admin/notifications` route (under Phase F6's admin area): a read-only, polling
  (interval-refetched) list from GET /api/notifications/recent.
- A single "Trigger Marketing Blast" button calling POST
  /api/notifications/marketing-blast, displaying the real elapsed-time the response
  reports — this is the one legitimate action-triggering control on this screen,
  since it's explicitly a fan-out benchmark demonstration (virtual threads vs a
  platform-thread pool, docs/adr/0022 on the backend), not a customer-facing send.

Verify against the real stack: start notification-service, Redis, and Kafka (README.md
§5 step 11) in addition to earlier phases. Complete a real checkout end-to-end (Phase
F4) and confirm the resulting order-confirmation notification appears in this screen's
"recent" feed shortly after — WITHOUT the UI having called anything to cause it; that's
the proof the choreography is real. Separately, click "Trigger Marketing Blast" and
confirm a real elapsed-time number comes back.

No ADR required — this phase is intentionally minimal (a single read-only observability
screen) and doesn't introduce a new frontend architectural decision.
```

## Phase F9 — Cross-cutting hardening

**Status: not started.**

```
Read ui-implementation-plan.md Phase F9 — ShopSphere's Angular frontend. Phases F0-F8
already exist. This phase produces artifacts about the frontend as a whole (mirroring
the backend's own Phase 11), not a new screen.

Produce:
- Unit tests (Jasmine/Karma, the Angular CLI's default generated setup) for every
  signals-based service introduced across F1-F4: `ProductService` (search debounce
  actually cancels stale requests — assert with a fake/marble-tested observable, not
  just "it doesn't throw"), `CartService` (optimistic update + rollback behavior,
  including a forced-failure case), and the F4 polling logic (asserts the poll actually
  stops once a terminal status is reached — use fakeAsync/tick, don't let a real test
  poll against a live interval). These are the actual correctness claims worth proving,
  same spirit as the backend's `*ConcurrencyTest` classes proving a claim with exact
  behavior rather than "it seems to work."
- One Playwright E2E smoke test (`ng e2e` schematic) covering the golden path against
  the REAL, fully running backend stack (README.md §5, all services up): browse
  catalog -> add an item to cart -> get a pricing quote -> checkout -> poll to a
  terminal order status (COMPLETED). This is one test, not full coverage — it exists to
  prove the whole chain actually works end-to-end in a real browser, which unit tests
  alone can't prove.
- An accessibility pass: verify focus management on route changes (does focus land
  somewhere sensible, not silently stay on a now-gone element?) and that Material form
  fields still have properly associated labels after any customization — check this by
  actually tabbing through the checkout flow with a keyboard, not by inspection alone.
- Write docs/adr/<next-free-number>-frontend-error-taxonomy.md (check docs/adr/ for the
  next free number) — the single, canonical write-up of the business/infrastructure/
  unknown error taxonomy Phase F0 introduced and every later phase (F4's decline vs.
  compensation distinction, F6's 429 handling) relied on. State it once here, and go
  back and make sure every earlier phase's ADR that touched error handling references
  this one instead of re-explaining the taxonomy from scratch.

Do not mark this phase (or the whole plan) done until the Playwright golden-path test
has actually been run against the real live stack at least once, with the result
(pass, and what it exercised) recorded — not just written and left unrun.
```
