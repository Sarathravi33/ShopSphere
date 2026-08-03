import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { Observable, catchError, debounceTime, distinctUntilChanged, of, switchMap, tap } from 'rxjs';

import { DEFAULT_PRODUCT_FILTERS, KeysetPage, Product, ProductFilters, sameFilters } from './catalog.model';

const PAGE_SIZE = 20;
const EMPTY_PAGE: KeysetPage<Product> = { items: [], nextCursor: null, hasMore: false };

/**
 * Signals-backed store (docs/adr/0028) for catalog browse/search. Filter changes flow
 * through one RxJS pipeline — debounceTime + distinctUntilChanged + switchMap — so
 * typing quickly cancels the previous in-flight request rather than racing it; "load
 * more" is a separate, imperative append onto the same items signal, driven by the
 * keyset cursor catalog-service returns (no OFFSET, no page numbers — see the
 * backend's docs/adr/0006).
 */
@Injectable({ providedIn: 'root' })
export class ProductService {
  private readonly http = inject(HttpClient);

  private readonly filtersSignal = signal<ProductFilters>(DEFAULT_PRODUCT_FILTERS);
  private readonly itemsSignal = signal<Product[]>([]);
  private readonly nextCursorSignal = signal<number | null>(null);
  private readonly hasMoreSignal = signal(false);
  private readonly loadingSignal = signal(false);
  private readonly loadingMoreSignal = signal(false);

  readonly filters = this.filtersSignal.asReadonly();
  readonly products = this.itemsSignal.asReadonly();
  readonly hasMore = this.hasMoreSignal.asReadonly();
  readonly loading = this.loadingSignal.asReadonly();
  readonly loadingMore = this.loadingMoreSignal.asReadonly();
  readonly isEmpty = computed(() => !this.loadingSignal() && this.itemsSignal().length === 0);

  constructor() {
    toObservable(this.filtersSignal)
      .pipe(
        debounceTime(300),
        distinctUntilChanged(sameFilters),
        tap(() => this.loadingSignal.set(true)),
        switchMap(filters => this.fetchPage(filters, undefined)),
      )
      .subscribe(page => {
        this.itemsSignal.set(page.items);
        this.nextCursorSignal.set(page.nextCursor);
        this.hasMoreSignal.set(page.hasMore);
        this.loadingSignal.set(false);
      });
  }

  setCategory(category: string): void {
    this.filtersSignal.update(f => ({ ...f, category }));
  }

  setPriceRange(minPrice: number | null, maxPrice: number | null): void {
    this.filtersSignal.update(f => ({ ...f, minPrice, maxPrice }));
  }

  setInStockOnly(inStock: boolean): void {
    this.filtersSignal.update(f => ({ ...f, inStock }));
  }

  loadMore(): void {
    const cursor = this.nextCursorSignal();
    if (cursor === null || this.loadingMoreSignal()) {
      return;
    }

    this.loadingMoreSignal.set(true);
    this.fetchPage(this.filtersSignal(), cursor).subscribe(page => {
      this.itemsSignal.update(items => [...items, ...page.items]);
      this.nextCursorSignal.set(page.nextCursor);
      this.hasMoreSignal.set(page.hasMore);
      this.loadingMoreSignal.set(false);
    });
  }

  /** Single-product lookup by sku; null on a 404 or any other failure. */
  getBySku(sku: string): Observable<Product | null> {
    return this.http
      .get<Product>(`/catalog-service/api/products/${encodeURIComponent(sku)}`)
      .pipe(catchError(() => of(null)));
  }

  private fetchPage(filters: ProductFilters, cursor: number | undefined): Observable<KeysetPage<Product>> {
    let params = new HttpParams().set('size', PAGE_SIZE);
    if (filters.category.trim()) {
      params = params.set('category', filters.category.trim());
    }
    if (filters.minPrice != null) {
      params = params.set('minPrice', filters.minPrice);
    }
    if (filters.maxPrice != null) {
      params = params.set('maxPrice', filters.maxPrice);
    }
    if (filters.inStock) {
      params = params.set('inStock', true);
    }
    if (cursor != null) {
      params = params.set('cursor', cursor);
    }

    return this.http.get<KeysetPage<Product>>('/catalog-service/api/products', { params }).pipe(
      // A failed page fetch resets loading state to an empty page rather than tearing
      // down this service's one long-lived filter subscription — the error toast
      // itself is already handled by core/interceptors/error-normalization.interceptor.
      catchError(() => of(EMPTY_PAGE)),
    );
  }
}
