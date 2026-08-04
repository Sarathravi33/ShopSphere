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

export interface AddOnSelection {
  giftWrap: boolean;
  extendedWarranty: boolean;
  insurance: boolean;
}

/** Shared by PricingQuoteComponent (F3) and CheckoutComponent (F4) — both collect the same three checkboxes into pricing-service/order-service's AddOn[] shape. */
export function toAddOnList(selection: AddOnSelection): AddOn[] {
  const addOns: AddOn[] = [];
  if (selection.giftWrap) {
    addOns.push('GIFT_WRAP');
  }
  if (selection.extendedWarranty) {
    addOns.push('EXTENDED_WARRANTY');
  }
  if (selection.insurance) {
    addOns.push('INSURANCE');
  }
  return addOns;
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
