import { ChangeDetectionStrategy, Component, ViewChild, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';

import { EnrichedCartService } from '../cart/enriched-cart.service';
import { ApiError } from '../core/http/api-error';
import { CustomerIdService } from '../core/services/customer-id.service';
import { PricingQuoteComponent } from '../pricing/pricing-quote/pricing-quote.component';
import { discountValueRequired, toAddOnList } from '../pricing/pricing.model';
import { CheckoutRequest } from '../orders/order.model';
import { OrderHistoryService } from '../orders/order-history.service';
import { OrderService } from '../orders/order.service';

@Component({
  selector: 'app-checkout',
  standalone: true,
  imports: [
    RouterLink,
    MatButtonModule,
    MatCheckboxModule,
    MatProgressSpinnerModule,
    PricingQuoteComponent,
  ],
  templateUrl: './checkout.component.html',
  styleUrl: './checkout.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CheckoutComponent {
  private readonly enrichedCart = inject(EnrichedCartService);
  private readonly customerIdService = inject(CustomerIdService);
  private readonly orderService = inject(OrderService);
  private readonly orderHistoryService = inject(OrderHistoryService);
  private readonly router = inject(Router);

  @ViewChild(PricingQuoteComponent) private pricingQuote?: PricingQuoteComponent;

  readonly cartEmpty = this.enrichedCart.isEmpty;
  readonly expedited = signal(false);
  readonly submitting = signal(false);

  // A synchronous 422/400 decline (business category, per core/http/api-error.ts) is
  // rendered right here, inline — never routed through the global interceptor's toast.
  // See docs/adr/0030 for why this distinction matters as much as the async outcome
  // OrderStatusComponent renders.
  readonly declineMessage = signal<string | null>(null);

  toggleExpedited(checked: boolean): void {
    this.expedited.set(checked);
  }

  placeOrder(): void {
    const quoteForm = this.pricingQuote?.form.getRawValue();
    if (!quoteForm || this.enrichedCart.isEmpty() || this.submitting()) {
      return;
    }

    const request: CheckoutRequest = {
      customerId: this.customerIdService.customerId,
      items: this.enrichedCart.lineItems().map(item => ({
        sku: item.sku,
        unitPrice: item.product!.price,
        quantity: item.quantity,
      })),
      discountType: quoteForm.discountType,
      discountValue: discountValueRequired(quoteForm.discountType) ? quoteForm.discountValue : null,
      addOns: toAddOnList(quoteForm),
      expedited: this.expedited(),
    };

    this.submitting.set(true);
    this.declineMessage.set(null);

    this.orderService.checkout(request).subscribe({
      next: result => {
        // Recorded (Phase F5) before navigating, so orderConfirmationGuard's
        // known-orders check already passes even without the fromCheckout state below
        // — the state is still passed for the normal, expected navigation path.
        this.orderHistoryService.addOrderId(result.orderId);
        this.router.navigate(['/orders', result.orderId], { state: { fromCheckout: true } });
      },
      error: (apiError: ApiError) => {
        this.submitting.set(false);
        if (apiError.category === 'business') {
          this.declineMessage.set(apiError.message);
        }
        // infrastructure/unknown categories are already toasted by
        // core/interceptors/error-normalization.interceptor.ts — nothing further to do.
      },
    });
  }
}
