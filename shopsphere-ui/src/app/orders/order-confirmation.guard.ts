import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

/**
 * Blocks direct navigation to /orders/:id (typed URL, bookmark, refresh) unless it
 * arrived via router navigation state set by CheckoutComponent right after a
 * successful checkout. Phase F5 (order history) will extend this to also allow ids
 * from the localStorage-backed known-orders list — for now, "arrived from checkout"
 * is the only legitimate path, per ui-implementation-plan.md's Phase F4 scope.
 */
export const orderConfirmationGuard: CanActivateFn = () => {
  const router = inject(Router);
  const state = router.getCurrentNavigation()?.extras.state;

  if (state?.['fromCheckout']) {
    return true;
  }

  router.navigate(['/cart']);
  return false;
};
