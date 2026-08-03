import { CurrencyPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';

import { Product } from '../../catalog/catalog.model';
import { ProductService } from '../../catalog/product.service';
import { CartService } from '../cart.service';

interface CartLineItem {
  sku: string;
  quantity: number;
  product: Product | null;
}

@Component({
  selector: 'app-cart-page',
  standalone: true,
  imports: [CurrencyPipe, RouterLink, MatButtonModule, MatIconModule, MatTableModule],
  templateUrl: './cart-page.component.html',
  styleUrl: './cart-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CartPageComponent {
  private readonly cartService = inject(CartService);
  private readonly productService = inject(ProductService);

  readonly displayedColumns = ['product', 'unitPrice', 'quantity', 'lineTotal', 'actions'];

  // Products aren't part of cart-service's own data (it only knows sku -> quantity,
  // see cart.model.ts) — this component composes CartService with ProductService,
  // one lookup per sku, cached here so a re-render never re-fetches an already-known
  // product.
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

  readonly lineItems = computed<CartLineItem[]>(() => {
    const cart = this.cartService.cart();
    const cache = this.productCacheSignal();
    return Object.entries(cart.items).map(([sku, quantity]) => ({
      sku,
      quantity,
      product: cache[sku] ?? null,
    }));
  });

  readonly isEmpty = computed(() => this.lineItems().length === 0);

  readonly grandTotal = computed(() =>
    this.lineItems().reduce((sum, item) => sum + (item.product?.price ?? 0) * item.quantity, 0),
  );

  increment(sku: string): void {
    this.cartService.addItem(sku, 1);
  }

  decrement(sku: string): void {
    this.cartService.decrementItem(sku);
  }

  remove(sku: string): void {
    this.cartService.removeItem(sku);
  }

  clear(): void {
    this.cartService.clearCart();
  }
}
