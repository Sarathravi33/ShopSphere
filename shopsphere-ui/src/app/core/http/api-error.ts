export type ApiErrorCategory = 'business' | 'infrastructure' | 'unknown';

export interface ApiError {
  message: string;
  category: ApiErrorCategory;
  status: number;
}

/**
 * Mirrors README.md's own documented distinction: a business decline (422, e.g.
 * order-service's Saga rejecting a payment; 400, e.g. order-service's
 * PricingRejectedException — "nothing was reserved, nothing to compensate"; 409, e.g.
 * "this SKU/order already exists" or "insufficient stock") is a normal, expected
 * outcome from the backend's own point of view, never an application error. Only
 * genuine infrastructure failures — a bulkhead/admission-gate rejection (429), a
 * circuit open or gateway failure (503/502) — are errors. Everything else is
 * unclassified.
 *
 * 400/409 are included deliberately, found by reading the backend's own controllers
 * rather than assumed: every 400 across this backend (catalog-service's create
 * validation, cart-service's add-item validation, order-service's pricing rejection)
 * and every 409 (catalog/inventory's "already exists," inventory's "insufficient
 * stock," batch-service's JobInstanceAlreadyCompleteException — Spring Batch
 * correctly refusing to redo completed work) is a client-input/business-rule/conflict
 * outcome the calling feature is expected to render inline, never a signal something
 * is broken.
 */
export function categorizeStatus(status: number): ApiErrorCategory {
  if (status === 400 || status === 409 || status === 422) {
    return 'business';
  }
  if (status === 429 || status === 502 || status === 503) {
    return 'infrastructure';
  }
  return 'unknown';
}

const DEFAULT_MESSAGES: Record<ApiErrorCategory, string> = {
  business: 'This request was declined.',
  infrastructure: 'The service is temporarily unavailable — please try again.',
  unknown: 'Something went wrong.',
};

export function defaultMessageFor(category: ApiErrorCategory): string {
  return DEFAULT_MESSAGES[category];
}
