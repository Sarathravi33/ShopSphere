import { HttpInterceptorFn } from '@angular/common/http';

import { environment } from '../../../environments/environment';

const ABSOLUTE_URL = /^https?:\/\//i;

/**
 * Every service in this app issues relative request paths (e.g.
 * "/catalog-service/api/products") — this is the one place that turns a relative path
 * into a real request target, via environment.gatewayBaseUrl. No other file in this
 * app is allowed to hardcode a host.
 */
export const baseUrlInterceptor: HttpInterceptorFn = (req, next) => {
  if (ABSOLUTE_URL.test(req.url)) {
    return next(req);
  }

  return next(req.clone({ url: `${environment.gatewayBaseUrl}${req.url}` }));
};
