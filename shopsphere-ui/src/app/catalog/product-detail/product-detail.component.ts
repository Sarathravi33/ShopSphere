import { CurrencyPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';

import { CartService } from '../../cart/cart.service';
import { NotificationService } from '../../core/services/notification.service';
import { Product } from '../catalog.model';

@Component({
  selector: 'app-product-detail',
  standalone: true,
  imports: [CurrencyPipe, RouterLink, MatButtonModule, MatCardModule, MatIconModule],
  templateUrl: './product-detail.component.html',
  styleUrl: './product-detail.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProductDetailComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly cartService = inject(CartService);
  private readonly notifications = inject(NotificationService);

  // Reactive (not snapshot) so this holds correctly if Angular reuses this component
  // instance across a direct sku-to-sku navigation, not just on first activation.
  readonly product = toSignal(
    this.route.data.pipe(map(data => data['product'] as Product | null)),
    { initialValue: null },
  );

  readonly quantity = signal(1);

  incrementQuantity(): void {
    this.quantity.update(q => q + 1);
  }

  decrementQuantity(): void {
    this.quantity.update(q => Math.max(1, q - 1));
  }

  addToCart(sku: string): void {
    this.cartService.addItem(sku, this.quantity());
    this.notifications.showSuccess(`Added ${this.quantity()} × ${sku} to cart`);
  }
}
