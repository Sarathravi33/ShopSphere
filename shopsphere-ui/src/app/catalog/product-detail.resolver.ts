import { inject } from '@angular/core';
import { ResolveFn } from '@angular/router';

import { Product } from './catalog.model';
import { ProductService } from './product.service';

/**
 * Resolves a product before the detail route activates, so ProductDetailComponent
 * never renders in a half-loaded state. Resolves to null (rather than letting the
 * navigation error out) when the sku doesn't exist or the request fails — the
 * component renders a "not found" state instead of a blank/broken route.
 */
export const productResolver: ResolveFn<Product | null> = route => {
  const productService = inject(ProductService);
  const sku = route.paramMap.get('sku')!;

  return productService.getBySku(sku);
};
