import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';

import { Product } from '../catalog/catalog.model';
import { ProductService } from '../catalog/product.service';
import { CartService } from './cart.service';

export interface EnrichedCartLineItem {
  sku: string;
  quantity: number;
  product: Product | null;
}

/**
 * cart-service's own data is only {sku -> quantity} (cart.model.ts) — it never knows
 * a product's name or price. This service composes CartService with catalog-service's
 * per-sku lookup (ProductService.getBySku) once per distinct sku, cached, so every
 * consumer that needs "what's in the cart, with real product details" (the cart page,
 * and the pricing quote preview embedded on it) reads the same enriched view instead
 * of each re-implementing this join. CartService itself stays scoped to cart data only
 * — this composition lives here, not inside it — per docs/adr/0028's "one focused
 * service per concern" convention.
 */
@Injectable({ providedIn: 'root' })
export class EnrichedCartService {
  private readonly cartService = inject(CartService);
  private readonly productService = inject(ProductService);

  private readonly productCacheSignal = signal<Record<string, Product | null>>({});

  constructor() {
    effect(() => {
      const skus = Object.keys(this.cartService.cart().items);
      const cache = untracked(this.productCacheSignal);
      const missing = skus.filter(sku => !(sku in cache));

      missing.forEach(sku => {
        this.productService.getBySku(sku).subscribe(product => {
          this.productCacheSignal.update(c => ({ ...c, [sku]: product }));
        });
      });
    });
  }

  readonly lineItems = computed<EnrichedCartLineItem[]>(() => {
    const cart = this.cartService.cart();
    const cache = this.productCacheSignal();
    return Object.entries(cart.items).map(([sku, quantity]) => ({
      sku,
      quantity,
      product: cache[sku] ?? null,
    }));
  });

  readonly isEmpty = computed(() => this.lineItems().length === 0);

  /** True once every line item's product lookup has resolved (successfully or not) — the point at which a consumer can build a request needing real unitPrice values. */
  readonly allResolved = computed(() => this.lineItems().every(item => item.product !== null));

  readonly grandTotal = computed(() =>
    this.lineItems().reduce((sum, item) => sum + (item.product?.price ?? 0) * item.quantity, 0),
  );
}
