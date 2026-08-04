import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  Router,
  RouterStateSnapshot,
  convertToParamMap,
  provideRouter,
} from '@angular/router';

import { OrderHistoryService } from './order-history.service';
import { orderConfirmationGuard } from './order-confirmation.guard';

const IGNORED_STATE_SNAPSHOT = {} as RouterStateSnapshot;

function routeSnapshotWithId(id: string): ActivatedRouteSnapshot {
  return { paramMap: convertToParamMap({ id }) } as unknown as ActivatedRouteSnapshot;
}

describe('orderConfirmationGuard', () => {
  beforeEach(() => {
    // OrderHistoryService/CustomerIdService are real localStorage-backed services
    // (not mocked) — clear between tests so one test's known-orders list can't leak
    // into another's "blocked" assertion.
    localStorage.clear();
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  it('blocks direct navigation when the id is neither in router state nor the known-orders list', () => {
    const router = TestBed.inject(Router);
    spyOn(router, 'getCurrentNavigation').and.returnValue({ extras: { state: undefined } } as never);
    spyOn(router, 'navigate');

    const result = TestBed.runInInjectionContext(() =>
      orderConfirmationGuard(routeSnapshotWithId('999999'), IGNORED_STATE_SNAPSHOT),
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
      orderConfirmationGuard(routeSnapshotWithId('42'), IGNORED_STATE_SNAPSHOT),
    );

    expect(result).toBeTrue();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('allows navigation when the id is already in the known-orders list, even with no router state', () => {
    const router = TestBed.inject(Router);
    spyOn(router, 'getCurrentNavigation').and.returnValue({ extras: { state: undefined } } as never);
    spyOn(router, 'navigate');

    TestBed.inject(OrderHistoryService).addOrderId(777);

    const result = TestBed.runInInjectionContext(() =>
      orderConfirmationGuard(routeSnapshotWithId('777'), IGNORED_STATE_SNAPSHOT),
    );

    expect(result).toBeTrue();
    expect(router.navigate).not.toHaveBeenCalled();
  });
});
