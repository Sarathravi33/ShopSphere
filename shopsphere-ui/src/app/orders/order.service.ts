import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { CheckoutRequest, CheckoutResult, Order } from './order.model';

@Injectable({ providedIn: 'root' })
export class OrderService {
  private readonly http = inject(HttpClient);

  /**
   * Deliberately does NOT catchError here (unlike ProductService/PricingService) —
   * CheckoutComponent needs the real, normalized ApiError (business vs infrastructure,
   * per core/http/api-error.ts) to decide whether to render an inline decline message
   * or let the global interceptor's toast handle it. Swallowing the error here would
   * make that distinction impossible for the caller to see.
   */
  checkout(request: CheckoutRequest): Observable<CheckoutResult> {
    return this.http.post<CheckoutResult>('/order-service/api/orders/checkout', request);
  }

  getById(id: number): Observable<Order> {
    return this.http.get<Order>(`/order-service/api/orders/${id}`);
  }
}
