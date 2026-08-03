import { HttpClient } from '@angular/common/http';
import { inject } from '@angular/core';
import { ResolveFn } from '@angular/router';
import { catchError, of } from 'rxjs';

import { Product } from './catalog.model';

/**
 * Resolves a product before the detail route activates, so ProductDetailComponent
 * never renders in a half-loaded state. Returns null (rather than letting the
 * navigation error out) when the sku doesn't exist or the request fails — the
 * component renders a "not found" state instead of a blank/broken route.
 */
export const productResolver: ResolveFn<Product | null> = route => {
  const http = inject(HttpClient);
  const sku = route.paramMap.get('sku')!;

  return http
    .get<Product>(`/catalog-service/api/products/${encodeURIComponent(sku)}`)
    .pipe(catchError(() => of(null)));
};
