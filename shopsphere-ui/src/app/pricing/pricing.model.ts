export type DiscountType = 'NONE' | 'PERCENTAGE' | 'FLAT_AMOUNT' | 'BOGO';

export type AddOn = 'GIFT_WRAP' | 'EXTENDED_WARRANTY' | 'INSURANCE';

export const ADD_ONS: { value: AddOn; label: string }[] = [
  { value: 'GIFT_WRAP', label: 'Gift wrap' },
  { value: 'EXTENDED_WARRANTY', label: 'Extended warranty' },
  { value: 'INSURANCE', label: 'Insurance' },
];

/** discountValue is required for PERCENTAGE/FLAT_AMOUNT, ignored for NONE/BOGO — mirrors pricing-service's PricingRequest exactly. */
export function discountValueRequired(discountType: DiscountType): boolean {
  return discountType === 'PERCENTAGE' || discountType === 'FLAT_AMOUNT';
}

export interface LineItemRequest {
  productId: string;
  unitPrice: number;
  quantity: number;
}

export interface PricingRequest {
  lineItems: LineItemRequest[];
  discountType: DiscountType;
  discountValue: number | null;
  addOns: AddOn[];
}

export interface AddOnLine {
  description: string;
  fee: number;
}

export interface PricingResponse {
  subtotal: number;
  discount: number;
  afterDiscount: number;
  addOns: AddOnLine[];
  total: number;
}
