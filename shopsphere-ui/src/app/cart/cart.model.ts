/** Mirrors cart-service's CartResponse exactly — cart-service knows only
 *  productId (sku) -> quantity, never price or name (that's catalog-service's job). */
export interface Cart {
  cartId: string;
  items: Record<string, number>;
}

export function emptyCart(cartId: string): Cart {
  return { cartId, items: {} };
}

export function totalQuantity(cart: Cart): number {
  return Object.values(cart.items).reduce((sum, quantity) => sum + quantity, 0);
}
