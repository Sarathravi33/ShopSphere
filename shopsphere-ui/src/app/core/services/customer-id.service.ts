import { Injectable } from '@angular/core';

const STORAGE_KEY = 'shopsphere.customerId';

/**
 * Stands in for real authentication, which does not exist anywhere in this backend —
 * every service is open, no login, no tokens. One pseudo-identity per browser,
 * persisted in localStorage, reused as both cart-service's cartId and order-service's
 * customerId (see ui-implementation-plan.md §2). Not a security mechanism.
 */
@Injectable({ providedIn: 'root' })
export class CustomerIdService {
  readonly customerId: string = this.resolveCustomerId();

  private resolveCustomerId(): string {
    const existing = localStorage.getItem(STORAGE_KEY);
    if (existing) {
      return existing;
    }

    const generated = crypto.randomUUID();
    localStorage.setItem(STORAGE_KEY, generated);
    return generated;
  }
}
