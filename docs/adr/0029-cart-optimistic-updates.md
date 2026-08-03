# 0029. Optimistic updates with rollback for the cart, not re-fetch-after-mutation

## Context
shopsphere-ui's Phase F2 (`ui-implementation-plan.md`) needs a cart page that stays
responsive under cart-service's own, already-documented merge semantics: `POST
/api/carts/{cartId}/items` **adds** to the existing quantity rather than setting it
(README.md: "merges to 5, doesn't overwrite" — verified again directly against
`CartService.addItem` on the backend). There is also no "set quantity" or "decrement by
N" endpoint — only add-quantity (merges) and remove-entire-line-item
(`DELETE /api/carts/{cartId}/items/{productId}`).

Two ways to keep the UI's cart signal in sync with the server after a mutation:

1. **Re-fetch after every mutation** — call the mutation endpoint, ignore its response,
   then `GET /api/carts/{cartId}` again to get the authoritative state.
2. **Optimistic update, reconciled or rolled back** — update the local signal
   immediately based on what the mutation *should* do, then either replace it with the
   mutation response's real result (every one of cart-service's write endpoints already
   returns the updated cart) or roll back to the exact prior snapshot if the call fails.

## Decision
Optimistic update, reconciled with the real response on success, rolled back to the
prior full snapshot on failure (`CartService.addItem`/`removeItem`/`decrementItem`/
`clearCart` in `shopsphere-ui/src/app/cart/cart.service.ts`).

## Why re-fetch-after-mutation was rejected, concretely
A naive re-fetch approach is simpler to write, but costs a real, visible flicker on
every single interaction:

```ts
// Rejected: re-fetch after every mutation.
addItem(productId: string, quantity: number): void {
  this.http.post(`/cart-service/api/carts/${this.cartId}/items`, { productId, quantity })
    .subscribe(() => this.refresh()); // GET again — cart briefly shows stale count,
}                                      // then jumps, on every click
```
Clicking "+" on a quantity stepper (the actual F2 UI, `CartPageComponent`) would show
the old count for a full round trip, then snap to the new one — worse, a rapid double
click means two in-flight `POST`s each followed by their own `GET`, racing each other
with no defined winner. The optimistic version updates the visible count in the same
tick as the click; cart-service's own merge semantics mean the local optimistic guess
(`current + quantity`) already matches what the server will compute, so the
reconciliation step on success is a no-op in the common case, not a correction.

## The compound decrement operation (`decrementItem`)
cart-service has no decrement/set-quantity primitive at all — decrementing a quantity
from 5 to 4 is only expressible as **two** real calls: remove the line item entirely,
then re-add it at the reduced quantity. `CartService.decrementItem` implements exactly
that, optimistically showing the reduced quantity immediately, but rolling back to the
**full prior cart snapshot** (not just undoing the local quantity edit) if either the
remove or the re-add call fails — a partial failure between the two calls must never
leave the UI's idea of the cart diverging from what cart-service actually holds. This
is the one piece of this ADR that's a genuine two-request compound operation, not a
single optimistic-update-then-reconcile pair, and it's worth flagging explicitly here
so a future reader doesn't assume cart-service grew a decrement endpoint it doesn't
have.

## Consequences
- Every mutation method follows the same shape: snapshot `previous = this.cartSignal()`
  before touching anything, update optimistically, `next: cart => this.cartSignal.set(cart)`
  on the real response, `error: () => this.cartSignal.set(previous)` on failure. A
  future contributor only needs to learn this one pattern once, consistent with
  `docs/adr/0028`'s "one shape per stateful service" convention.
- The error toast itself is already handled by `core/interceptors/error-normalization.interceptor.ts`
  (Phase F0) — `CartService`'s `error` callbacks only need to restore state, not show
  anything themselves.
- `CartPageComponent` and the toolbar's cart badge both read `CartService.cart`/
  `itemCount` directly — no component holds its own duplicate copy of cart state,
  per the plan's F2 senior-assessment bar.

## Alternatives rejected
- **Re-fetch after every mutation**: rejected above — real, visible flicker and a race
  between concurrent double-clicks with no defined resolution.
- **Debounce/batch rapid quantity clicks before calling the server at all**: rejected
  as unnecessary complexity for this app's scale — cart-service's merge-add semantics
  already make repeated `+1` calls safe to fire individually (no risk of overwriting
  a concurrent update the way a "set absolute quantity" endpoint would need debouncing
  to avoid).
- **A single "setQuantity" client-side abstraction hiding the compound decrement**:
  considered, but naming it `setQuantity` would imply cart-service has a matching
  primitive it doesn't — `decrementItem`'s name and Javadoc-style comment are
  deliberately explicit that it's remove-then-re-add under the hood.
