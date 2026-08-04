import { CurrencyPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';

import { PricingQuoteComponent } from '../../pricing/pricing-quote/pricing-quote.component';
import { CartService } from '../cart.service';
import { EnrichedCartService } from '../enriched-cart.service';

@Component({
  selector: 'app-cart-page',
  standalone: true,
  imports: [CurrencyPipe, RouterLink, MatButtonModule, MatIconModule, MatTableModule, PricingQuoteComponent],
  templateUrl: './cart-page.component.html',
  styleUrl: './cart-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CartPageComponent {
  private readonly cartService = inject(CartService);
  private readonly enrichedCart = inject(EnrichedCartService);

  readonly displayedColumns = ['product', 'unitPrice', 'quantity', 'lineTotal', 'actions'];

  readonly lineItems = this.enrichedCart.lineItems;
  readonly isEmpty = this.enrichedCart.isEmpty;
  readonly grandTotal = this.enrichedCart.grandTotal;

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
