import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { InventoryItem } from './inventory.model';

/**
 * Deliberately no catchError anywhere here — AdminInventoryComponent needs the real,
 * normalized ApiError (specifically to distinguish a 429 admission-gate rejection
 * from every other failure, per docs/adr/0010 on the backend) rather than a
 * pre-swallowed null.
 */
@Injectable({ providedIn: 'root' })
export class InventoryService {
  private readonly http = inject(HttpClient);

  getBySku(sku: string): Observable<InventoryItem> {
    return this.http.get<InventoryItem>(`/inventory-service/api/inventory/${encodeURIComponent(sku)}`);
  }

  create(sku: string, initialQuantity: number): Observable<InventoryItem> {
    return this.http.post<InventoryItem>('/inventory-service/api/inventory', { sku, initialQuantity });
  }

  decrement(sku: string, quantity: number): Observable<InventoryItem> {
    return this.http.post<InventoryItem>(
      `/inventory-service/api/inventory/${encodeURIComponent(sku)}/decrement`,
      { quantity },
    );
  }

  release(sku: string, quantity: number): Observable<InventoryItem> {
    return this.http.post<InventoryItem>(
      `/inventory-service/api/inventory/${encodeURIComponent(sku)}/release`,
      { quantity },
    );
  }
}
