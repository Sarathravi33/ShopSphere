import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, provideRouter } from '@angular/router';

import { orderConfirmationGuard } from './order-confirmation.guard';

// The guard reads neither argument — it only cares about the in-flight navigation's
// own state, via Router.getCurrentNavigation().
const IGNORED_ROUTE_SNAPSHOT = {} as ActivatedRouteSnapshot;
const IGNORED_STATE_SNAPSHOT = {} as RouterStateSnapshot;

describe('orderConfirmationGuard', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  it('blocks direct navigation (no fromCheckout state) and redirects to /cart', () => {
    const router = TestBed.inject(Router);
    spyOn(router, 'getCurrentNavigation').and.returnValue({ extras: { state: undefined } } as never);
    spyOn(router, 'navigate');

    const result = TestBed.runInInjectionContext(() =>
      orderConfirmationGuard(IGNORED_ROUTE_SNAPSHOT, IGNORED_STATE_SNAPSHOT),
    );

    expect(result).toBeFalse();
    expect(router.navigate).toHaveBeenCalledWith(['/cart']);
  });

  it('allows navigation that arrived from checkout (fromCheckout state present)', () => {
    const router = TestBed.inject(Router);
    spyOn(router, 'getCurrentNavigation').and.returnValue({
      extras: { state: { fromCheckout: true } },
    } as never);
    spyOn(router, 'navigate');

    const result = TestBed.runInInjectionContext(() =>
      orderConfirmationGuard(IGNORED_ROUTE_SNAPSHOT, IGNORED_STATE_SNAPSHOT),
    );

    expect(result).toBeTrue();
    expect(router.navigate).not.toHaveBeenCalled();
  });
});
