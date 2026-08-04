import { Injectable, inject, signal } from '@angular/core';

import { CustomerIdService } from '../core/services/customer-id.service';

/**
 * order-service has no "list orders for a customer" endpoint (verified against
 * OrderController directly, not assumed) — this is a deliberate, documented
 * client-side-only workaround, not a real order history: every successful checkout's
 * orderId is remembered here, in localStorage, keyed by the pseudo-customerId
 * (CustomerIdService, Phase F0). One browser, one history. Clearing site data loses
 * it; a different browser/device never sees it. See ui-implementation-plan.md's
 * Phase F5 section for why this scoping is a deliberate choice, not a gap to
 * eventually "fix" by inventing a backend endpoint here.
 */
@Injectable({ providedIn: 'root' })
export class OrderHistoryService {
  private readonly customerId = inject(CustomerIdService).customerId;
  private readonly storageKey = `shopsphere.orderHistory.${this.customerId}`;

  private readonly orderIdsSignal = signal<number[]>(this.readFromStorage());
  readonly orderIds = this.orderIdsSignal.asReadonly();

  /** Most-recent-first; re-adding an id already present just moves it to the front rather than duplicating it. */
  addOrderId(orderId: number): void {
    this.orderIdsSignal.update(ids => {
      const next = [orderId, ...ids.filter(id => id !== orderId)];
      this.writeToStorage(next);
      return next;
    });
  }

  has(orderId: number): boolean {
    return this.orderIdsSignal().includes(orderId);
  }

  private readFromStorage(): number[] {
    try {
      const raw = localStorage.getItem(this.storageKey);
      if (!raw) {
        return [];
      }
      const parsed = JSON.parse(raw);
      return Array.isArray(parsed) ? parsed.filter((value): value is number => typeof value === 'number') : [];
    } catch {
      return [];
    }
  }

  private writeToStorage(ids: number[]): void {
    localStorage.setItem(this.storageKey, JSON.stringify(ids));
  }
}
