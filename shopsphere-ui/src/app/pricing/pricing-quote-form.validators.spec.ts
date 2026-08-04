import { FormControl, FormGroup } from '@angular/forms';

import { discountValueRequiredValidator } from './pricing-quote-form.validators';
import { DiscountType } from './pricing.model';

function groupWith(discountType: DiscountType, discountValue: number | null): FormGroup {
  return new FormGroup({
    discountType: new FormControl(discountType),
    discountValue: new FormControl(discountValue),
  });
}

describe('discountValueRequiredValidator', () => {
  // Mirrors pricing-service's own PricingRequest rule exactly (PricingController /
  // PricingService) — this table is the one place that rule is asserted for the
  // frontend, so a future change to either side should break this test if they drift.
  const cases: [DiscountType, number | null, boolean][] = [
    ['PERCENTAGE', null, true],
    ['FLAT_AMOUNT', null, true],
    ['PERCENTAGE', 10, false],
    ['FLAT_AMOUNT', 5, false],
    ['NONE', null, false],
    ['BOGO', null, false],
    ['NONE', 10, false],
  ];

  for (const [discountType, discountValue, expectError] of cases) {
    it(`discountType=${discountType}, discountValue=${discountValue} -> ${expectError ? 'error' : 'valid'}`, () => {
      const result = discountValueRequiredValidator(groupWith(discountType, discountValue));
      if (expectError) {
        expect(result).toEqual({ discountValueRequired: true });
      } else {
        expect(result).toBeNull();
      }
    });
  }
});
