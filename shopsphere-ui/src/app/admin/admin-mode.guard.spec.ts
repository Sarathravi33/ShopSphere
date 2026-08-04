import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, provideRouter } from '@angular/router';

import { AdminModeService } from './admin-mode.service';
import { adminModeGuard } from './admin-mode.guard';

const IGNORED_ROUTE_SNAPSHOT = {} as ActivatedRouteSnapshot;
const IGNORED_STATE_SNAPSHOT = {} as RouterStateSnapshot;

describe('adminModeGuard', () => {
  beforeEach(() => {
    // AdminModeService is real sessionStorage-backed state — clear between tests so
    // one test's toggle can't leak into another's "off by default" assertion.
    sessionStorage.clear();
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  it('blocks navigation when admin mode is off, and redirects home', () => {
    const router = TestBed.inject(Router);
    spyOn(router, 'navigate');

    const result = TestBed.runInInjectionContext(() =>
      adminModeGuard(IGNORED_ROUTE_SNAPSHOT, IGNORED_STATE_SNAPSHOT),
    );

    expect(result).toBeFalse();
    expect(router.navigate).toHaveBeenCalledWith(['/']);
  });

  it('allows navigation once admin mode is toggled on', () => {
    TestBed.inject(AdminModeService).set(true);
    const router = TestBed.inject(Router);
    spyOn(router, 'navigate');

    const result = TestBed.runInInjectionContext(() =>
      adminModeGuard(IGNORED_ROUTE_SNAPSHOT, IGNORED_STATE_SNAPSHOT),
    );

    expect(result).toBeTrue();
    expect(router.navigate).not.toHaveBeenCalled();
  });
});
