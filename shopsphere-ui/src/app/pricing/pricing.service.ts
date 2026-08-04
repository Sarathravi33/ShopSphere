import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, of } from 'rxjs';

import { PricingRequest, PricingResponse } from './pricing.model';

@Injectable({ providedIn: 'root' })
export class PricingService {
  private readonly http = inject(HttpClient);

  /** Null on any failure (validation 400, infra failure) — the caller renders "no quote available" rather than crashing the live-recalculation pipeline. */
  quote(request: PricingRequest): Observable<PricingResponse | null> {
    return this.http
      .post<PricingResponse>('/pricing-service/api/pricing/quote', request)
      .pipe(catchError(() => of(null)));
  }
}
