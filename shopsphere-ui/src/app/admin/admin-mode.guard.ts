import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { AdminModeService } from './admin-mode.service';

/**
 * Gates the /admin area behind AdminModeService's toggle — UI-only navigation
 * organization, NOT a security boundary. This backend has no authentication
 * anywhere at all, so there is nothing to actually secure here; the toggle exists
 * purely to keep operational screens out of the default nav for a typical shopper.
 * Never treat this guard as protecting anything real.
 */
export const adminModeGuard: CanActivateFn = () => {
  if (inject(AdminModeService).enabled()) {
    return true;
  }

  inject(Router).navigate(['/']);
  return false;
};
