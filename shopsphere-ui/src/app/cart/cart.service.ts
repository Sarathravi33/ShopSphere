import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';

import { CustomerIdService } from '../core/services/customer-id.service';
import { Cart, emptyCart, totalQuantity } from './cart.model';

/**
 * Signals-backed store (docs/adr/0028) for the cart. Every mutation updates the
 * signal optimistically first, then reconciles with (or rolls back to the prior
 * snapshot on failure from) cart-service's real response — see docs/adr/0029 for why
 * this beats a simpler "re-fetch after every mutation" approach given cart-service's
 * own merge semantics (README: "merges to 5, doesn't overwrite").
 *
 * cart-service has no per-user auth (this backend has none anywhere) — the pseudo
 * customerId from CustomerIdService (Phase F0) doubles as the cartId, one cart per
 * browser identity.
 */
@Injectable({ providedIn: 'root' })
export class CartService {
  private readonly http = inject(HttpClient);
  private readonly cartId = inject(CustomerIdService).customerId;

  private readonly cartSignal = signal<Cart>(emptyCart(this.cartId));
  readonly cart = this.cartSignal.asReadonly();
  readonly itemCount = computed(() => totalQuantity(this.cartSignal()));

  constructor() {
    this.refresh();
  }

  refresh(): void {
    this.http.get<Cart>(`/cart-service/api/carts/${this.cartId}`).subscribe(cart => this.cartSignal.set(cart));
  }

  /** Adds to the existing quantity if the product is already in the cart (cart-service's own merge semantics). */
  addItem(productId: string, quantity: number): void {
    const previous = this.cartSignal();
    this.cartSignal.update(cart => ({
      ...cart,
      items: { ...cart.items, [productId]: (cart.items[productId] ?? 0) + quantity },
    }));

    this.http
      .post<Cart>(`/cart-service/api/carts/${this.cartId}/items`, { productId, quantity })
      .subscribe({
        next: cart => this.cartSignal.set(cart),
        error: () => this.cartSignal.set(previous),
      });
  }

  removeItem(productId: string): void {
    const previous = this.cartSignal();
    this.cartSignal.update(cart => {
      const items = { ...cart.items };
      delete items[productId];
      return { ...cart, items };
    });

    this.http
      .delete<Cart>(`/cart-service/api/carts/${this.cartId}/items/${encodeURIComponent(productId)}`)
      .subscribe({
        next: cart => this.cartSignal.set(cart),
        error: () => this.cartSignal.set(previous),
      });
  }

  /**
   * cart-service has no "set quantity" or "decrement by N" endpoint — only
   * add-quantity (merges) and remove-entire-line-item. Decrementing by 1 is
   * therefore a genuine two-call compound operation (remove, then re-add the
   * reduced quantity), not a single backend primitive — see docs/adr/0029.
   * Rolls back to the FULL prior cart snapshot if either call fails, so a failure
   * partway through can never leave the cart looking different from what
   * cart-service actually holds.
   */
  decrementItem(productId: string): void {
    const previous = this.cartSignal();
    const currentQuantity = previous.items[productId] ?? 0;

    if (currentQuantity <= 1) {
      this.removeItem(productId);
      return;
    }

    const remaining = currentQuantity - 1;
    this.cartSignal.update(cart => ({ ...cart, items: { ...cart.items, [productId]: remaining } }));

    this.http
      .delete<Cart>(`/cart-service/api/carts/${this.cartId}/items/${encodeURIComponent(productId)}`)
      .subscribe({
        next: () =>
          this.http
            .post<Cart>(`/cart-service/api/carts/${this.cartId}/items`, { productId, quantity: remaining })
            .subscribe({
              next: cart => this.cartSignal.set(cart),
              error: () => this.cartSignal.set(previous),
            }),
        error: () => this.cartSignal.set(previous),
      });
  }

  clearCart(): void {
    const previous = this.cartSignal();
    this.cartSignal.set(emptyCart(this.cartId));

    this.http.delete<void>(`/cart-service/api/carts/${this.cartId}`).subscribe({
      error: () => this.cartSignal.set(previous),
    });
  }
}
