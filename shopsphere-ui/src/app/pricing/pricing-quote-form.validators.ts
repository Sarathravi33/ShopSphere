import { AbstractControl, ValidationErrors } from '@angular/forms';

import { DiscountType, discountValueRequired } from './pricing.model';

/**
 * Mirrors pricing-service's own PricingRequest rule exactly (see PricingController's
 * Javadoc): discountValue is required for PERCENTAGE/FLAT_AMOUNT, ignored for
 * NONE/BOGO. Client-side validation as a UX nicety — never a substitute for the
 * server's own check, which still runs regardless.
 */
export function discountValueRequiredValidator(group: AbstractControl): ValidationErrors | null {
  const discountType = group.get('discountType')?.value as DiscountType | undefined;
  const discountValue = group.get('discountValue')?.value as number | null | undefined;

  if (discountType && discountValueRequired(discountType) && (discountValue === null || discountValue === undefined)) {
    return { discountValueRequired: true };
  }

  return null;
}
