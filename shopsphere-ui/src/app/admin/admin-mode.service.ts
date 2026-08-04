import { Injectable, signal } from '@angular/core';

const STORAGE_KEY = 'shopsphere.adminMode';

/**
 * A client-side-only toggle gating the /admin nav area — sessionStorage-persisted so
 * it survives a page reload within the same tab, but nothing more. This is NOT a
 * security mechanism: this backend has no authentication anywhere at all, so there is
 * no real access boundary to enforce here in the first place. See
 * docs/adr/0031-admin-area-route-gating.md and adminModeGuard's own comment.
 */
@Injectable({ providedIn: 'root' })
export class AdminModeService {
  private readonly enabledSignal = signal(this.readFromStorage());
  readonly enabled = this.enabledSignal.asReadonly();

  set(enabled: boolean): void {
    this.enabledSignal.set(enabled);
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(enabled));
  }

  toggle(): void {
    this.set(!this.enabledSignal());
  }

  private readFromStorage(): boolean {
    try {
      return JSON.parse(sessionStorage.getItem(STORAGE_KEY) ?? 'false') === true;
    } catch {
      return false;
    }
  }
}
