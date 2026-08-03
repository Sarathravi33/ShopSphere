import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';

import { ApiError, categorizeStatus, defaultMessageFor } from '../http/api-error';
import { NotificationService } from '../services/notification.service';

/**
 * The one place every HTTP error in this app passes through. Normalizes whatever shape
 * a backend service's error body happens to have into a single ApiError, categorized
 * per api-error.ts's business/infrastructure/unknown taxonomy.
 *
 * `business` errors (a Saga decline, a validation rejection) are NOT toasted here —
 * they're expected, normal outcomes the calling component is expected to render inline
 * (see Phase F4's checkout screen for the reason this matters). Only
 * infrastructure/unknown failures produce a generic snackbar; anything a user needs to
 * actually read and act on is the calling feature's job, not this interceptor's.
 */
export const errorNormalizationInterceptor: HttpInterceptorFn = (req, next) => {
  const notifications = inject(NotificationService);

  return next(req).pipe(
    catchError((error: unknown) => {
      const apiError = toApiError(error);

      if (apiError.category !== 'business') {
        notifications.showError(apiError);
      }

      return throwError(() => apiError);
    }),
  );
};

function toApiError(error: unknown): ApiError {
  if (!(error instanceof HttpErrorResponse)) {
    return { message: 'An unexpected error occurred.', category: 'unknown', status: 0 };
  }

  const category = categorizeStatus(error.status);
  return {
    message: extractMessage(error) ?? defaultMessageFor(category),
    category,
    status: error.status,
  };
}

function extractMessage(error: HttpErrorResponse): string | null {
  const body = error.error;
  if (typeof body === 'string' && body.trim().length > 0) {
    return body;
  }
  if (body && typeof body === 'object') {
    const candidate = (body as Record<string, unknown>)['message'] ?? (body as Record<string, unknown>)['reason'];
    if (typeof candidate === 'string' && candidate.trim().length > 0) {
      return candidate;
    }
  }
  return null;
}
