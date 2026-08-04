import { AddOn, DiscountType } from '../pricing/pricing.model';

export type OrderStatus =
  | 'PENDING'
  | 'INVENTORY_RESERVED'
  | 'PAYMENT_CHARGED'
  | 'SHIPMENT_CREATED'
  | 'COMPLETED'
  | 'COMPENSATING'
  | 'CANCELLED';

const TERMINAL_STATUSES: ReadonlySet<OrderStatus> = new Set(['COMPLETED', 'CANCELLED']);

/** Mirrors order-service's own OrderStatus enum (Order.java) — COMPLETED/CANCELLED are the only states the Saga never leaves once reached. */
export function isTerminalOrderStatus(status: OrderStatus): boolean {
  return TERMINAL_STATUSES.has(status);
}

/** order-service's CheckoutLineItem uses "sku", not "productId" — different field name than pricing-service's LineItemRequest for the same concept. */
export interface CheckoutLineItem {
  sku: string;
  unitPrice: number;
  quantity: number;
}

export interface CheckoutRequest {
  customerId: string;
  items: CheckoutLineItem[];
  discountType: DiscountType;
  discountValue: number | null;
  addOns: AddOn[];
  expedited: boolean;
}

export interface CheckoutResult {
  orderId: number;
  status: OrderStatus;
  total: number;
}

/** order-service's OrderItemResponse uses "productId" (unlike CheckoutLineItem's "sku") — matches the entity's own field naming. */
export interface OrderItem {
  productId: string;
  quantity: number;
  unitPrice: number;
}

export interface Order {
  id: number;
  customerId: string;
  status: OrderStatus;
  totalAmount: number;
  expedited: boolean;
  createdAt: string;
  items: OrderItem[];
}
