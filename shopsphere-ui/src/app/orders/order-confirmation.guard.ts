import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { OrderHistoryService } from './order-history.service';

/**
 * Blocks direct navigation to /orders/:id (typed URL, bookmark, refresh) unless it
 * either arrived via router navigation state set by CheckoutComponent right after a
 * successful checkout, or the id is already in the localStorage-backed known-orders
 * list (Phase F5's OrderHistoryService) — e.g. clicking through from /orders, or
 * revisiting a link to an order this browser genuinely placed before.
 */
export const orderConfirmationGuard: CanActivateFn = route => {
  const router = inject(Router);
  const orderHistory = inject(OrderHistoryService);
  const state = router.getCurrentNavigation()?.extras.state;

  if (state?.['fromCheckout']) {
    return true;
  }

  const id = Number(route.paramMap.get('id'));
  if (orderHistory.has(id)) {
    return true;
  }

  router.navigate(['/cart']);
  return false;
};
