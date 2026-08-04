import { CurrencyPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { combineLatest, debounceTime, distinctUntilChanged, filter, map, startWith, switchMap } from 'rxjs';

import { EnrichedCartLineItem, EnrichedCartService } from '../../cart/enriched-cart.service';
import { discountValueRequiredValidator } from '../pricing-quote-form.validators';
import { AddOn, DiscountType, PricingRequest, discountValueRequired as isDiscountValueRequired } from '../pricing.model';
import { PricingService } from '../pricing.service';

interface PricingQuoteFormValue {
  discountType: DiscountType;
  discountValue: number | null;
  giftWrap: boolean;
  extendedWarranty: boolean;
  insurance: boolean;
}

/**
 * Quotes the current cart. Standalone and reusable on purpose — embedded on /cart for
 * now so it's exercisable end to end; Phase F4's checkout flow hosts this same
 * component rather than duplicating it (ui-implementation-plan.md Phase F3).
 */
@Component({
  selector: 'app-pricing-quote',
  standalone: true,
  imports: [CurrencyPipe, ReactiveFormsModule, MatCheckboxModule, MatFormFieldModule, MatInputModule, MatSelectModule],
  templateUrl: './pricing-quote.component.html',
  styleUrl: './pricing-quote.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PricingQuoteComponent {
  private readonly enrichedCart = inject(EnrichedCartService);
  private readonly pricingService = inject(PricingService);

  readonly cartEmpty = this.enrichedCart.isEmpty;

  readonly form = new FormGroup(
    {
      discountType: new FormControl<DiscountType>('NONE', { nonNullable: true }),
      discountValue: new FormControl<number | null>(null),
      giftWrap: new FormControl(false, { nonNullable: true }),
      extendedWarranty: new FormControl(false, { nonNullable: true }),
      insurance: new FormControl(false, { nonNullable: true }),
    },
    { validators: discountValueRequiredValidator },
  );

  // .getRawValue() (not the emitted partial value) so this stream is always the
  // fully-typed PricingQuoteFormValue, never Partial<...> — valueChanges' own emitted
  // value type allows for controls being removed dynamically, which never happens
  // here, but TypeScript doesn't know that.
  private readonly formValue$ = this.form.valueChanges.pipe(
    startWith(null),
    map(() => this.form.getRawValue()),
  );
  private readonly cartLineItems$ = toObservable(this.enrichedCart.lineItems);
  private readonly cartResolved$ = toObservable(this.enrichedCart.allResolved);

  readonly quote = toSignal(
    combineLatest([this.formValue$, this.cartLineItems$, this.cartResolved$]).pipe(
      debounceTime(300),
      filter(([, items, resolved]) => resolved && items.length > 0 && this.form.valid),
      map(([formValue, items]) => buildPricingRequest(formValue, items)),
      distinctUntilChanged((a, b) => JSON.stringify(a) === JSON.stringify(b)),
      switchMap(request => this.pricingService.quote(request)),
    ),
    { initialValue: null },
  );

  discountValueRequired(): boolean {
    return isDiscountValueRequired(this.form.controls.discountType.value);
  }
}

function buildPricingRequest(formValue: PricingQuoteFormValue, items: EnrichedCartLineItem[]): PricingRequest {
  const addOns: AddOn[] = [];
  if (formValue.giftWrap) {
    addOns.push('GIFT_WRAP');
  }
  if (formValue.extendedWarranty) {
    addOns.push('EXTENDED_WARRANTY');
  }
  if (formValue.insurance) {
    addOns.push('INSURANCE');
  }

  return {
    lineItems: items.map(item => ({
      productId: item.sku,
      unitPrice: item.product!.price,
      quantity: item.quantity,
    })),
    discountType: formValue.discountType,
    discountValue: isDiscountValueRequired(formValue.discountType) ? formValue.discountValue : null,
    addOns,
  };
}
