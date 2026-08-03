export interface Product {
  id: number;
  sku: string;
  name: string;
  description: string;
  category: string;
  price: number;
  stockQuantity: number;
  inStock: boolean;
}

export interface KeysetPage<T> {
  items: T[];
  nextCursor: number | null;
  hasMore: boolean;
}

export interface ProductFilters {
  category: string;
  minPrice: number | null;
  maxPrice: number | null;
  inStock: boolean;
}

export const DEFAULT_PRODUCT_FILTERS: ProductFilters = {
  category: '',
  minPrice: null,
  maxPrice: null,
  inStock: false,
};

export function sameFilters(a: ProductFilters, b: ProductFilters): boolean {
  return (
    a.category === b.category &&
    a.minPrice === b.minPrice &&
    a.maxPrice === b.maxPrice &&
    a.inStock === b.inStock
  );
}
