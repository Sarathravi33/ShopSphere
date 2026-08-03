# 0028. Angular Signals + plain services, not NgRx, for shopsphere-ui state

## Context
shopsphere-ui (Phase F0 onward, see `ui-implementation-plan.md`) needs a small amount of
genuinely cross-cutting client state:

- Cart contents (added in F2) — read by the toolbar badge, the cart page, and the
  checkout flow.
- In-flight order/Saga status (F4) — order-service's checkout is asynchronous
  (`PAYMENT_CHARGED` now, `COMPLETED`/`CANCELLED` moments later), so something has to
  hold "the order I'm currently watching" while a poll loop updates it.
- A client-side "admin mode" flag (F6) gating a nav area — not security, just UI
  organization (this backend has no real authentication anywhere).
- The pseudo-`customerId`/`cartId` identity (F0, `CustomerIdService`) — read by every
  later phase's HTTP calls.

None of this is deep or write-heavy: no undo/redo requirement, no need to replay state
for debugging, no state shared across more than a handful of components at a time.

## Decision
State lives in plain `@Injectable({ providedIn: 'root' })` services, each holding one or
more Angular `signal`s (and `computed`s derived from them) as its source of truth — no
NgRx store, no actions/reducers/effects. RxJS is still used underneath, for async
composition (debounced search, `combineLatest`-style derivation, `interval`+`switchMap`
polling) — its output is converted to a signal at the service boundary (`toSignal`)
rather than RxJS observables being threaded through every component that needs the
value.

## Why this way round, concretely

### What NgRx would have cost here
NgRx's unit of work is action -> reducer -> selector, even for a change as simple as
"add one item to the cart":

```ts
// NgRx shape for the same CartService.addItem call this app actually has:
this.store.dispatch(CartActions.addItemRequested({ productId, quantity }));
// ...a reducer sets a "pending" flag...
// ...an effect calls HttpClient, dispatches addItemSucceeded/addItemFailed...
// ...a second reducer case updates state on success...
// ...a selector re-derives itemCount...
// ...a component subscribes via the Store's select() and the async pipe.
```

Every one of those layers is a real file, a real thing to test, and a real thing a
future contributor has to trace through to answer "what happens when I add an item."
For a genuinely small, shallow state shape, that's ceremony with no payoff — nothing
here needs time-travel debugging, action replay, or a single global state tree spanning
dozens of feature areas.

### What the Signals version actually looks like
```ts
@Injectable({ providedIn: 'root' })
export class CartService {
  private readonly _cart = signal<Cart>(emptyCart());
  readonly cart = this._cart.asReadonly();
  readonly itemCount = computed(() =>
    this._cart().items.reduce((sum, item) => sum + item.quantity, 0),
  );

  addItem(productId: string, quantity: number): void {
    const previous = this._cart();
    this._cart.update(cart => optimisticallyAdd(cart, productId, quantity)); // F2
    this.http.post(...).subscribe({
      error: () => this._cart.set(previous), // rollback
    });
  }
}
```
One file, one place to read to understand the whole lifecycle of an add-to-cart call —
including the optimistic-update-and-rollback behavior F2 needs, which would otherwise
be two extra NgRx action types (`addItemSucceeded`/`addItemFailed`) plus reducer cases
just to express "put it back the way it was."

## Consequences
- Every stateful service in this app (`CustomerIdService`, `CartService`, `ProductService`,
  the F4 order-status store, F6's `AdminModeService`) follows the same shape: private
  writable signal(s), a public readonly view, `computed`s for anything derived. A new
  contributor only needs to learn this one pattern once.
- Components read state via signals directly in templates (no `async` pipe, no manual
  subscribe/unsubscribe, no risk of a leaked subscription) — `OnPush` change detection
  works correctly by construction, since signal reads are what trigger Angular's
  reactivity here.
- RxJS isn't eliminated — F1's debounced search and F4's status polling are exactly the
  kind of async composition RxJS is for. The rule is: RxJS composes the async pipeline,
  `toSignal`/the service's own subscribe callback lands the result in state — components
  never hold a raw `Observable` of app state themselves.
- If a future phase genuinely needs cross-component undo/redo, action replay for
  debugging a hard-to-reproduce bug, or a state tree spanning far more feature areas
  than F0-F9 currently plans, that's the concrete signal (no pun intended) to revisit
  this decision and consider NgRx — not "the app has grown" on its own.

## Alternatives rejected
- **NgRx**: rejected for now per the ceremony-vs-payoff argument above — genuinely the
  right call for a larger app with deep, long-lived, cross-team state, which this isn't.
- **A single global "AppStateService" signal object**: rejected in favor of one focused
  service per concern (`CartService`, `ProductService`, ...) — a single god-object signal
  would recreate exactly the "everything touches everything" problem NgRx's
  feature-scoped stores exist to avoid, just without the tooling to manage it.
- **Plain RxJS `BehaviorSubject`s instead of signals**: rejected — signals give the same
  "hold a current value, notify on change" behavior with less boilerplate (no manual
  `.next()`/`.asObservable()` pairs, no subscription cleanup in components) and are the
  framework-native direction Angular 19 itself is built around.
