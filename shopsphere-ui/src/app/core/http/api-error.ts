export type ApiErrorCategory = 'business' | 'infrastructure' | 'unknown';

export interface ApiError {
  message: string;
  category: ApiErrorCategory;
  status: number;
}

/**
 * Mirrors README.md's own documented distinction: a business decline (422, e.g.
 * order-service's Saga rejecting a payment) is a normal, expected outcome from the
 * backend's own point of view, never an application error. Only genuine
 * infrastructure failures — a bulkhead/admission-gate rejection (429), a circuit open
 * or gateway failure (503/502) — are errors. Everything else is unclassified.
 */
export function categorizeStatus(status: number): ApiErrorCategory {
  if (status === 422) {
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
