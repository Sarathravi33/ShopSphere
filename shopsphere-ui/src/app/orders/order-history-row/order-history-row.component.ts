import { CurrencyPipe, DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { catchError, of } from 'rxjs';

import { Order } from '../order.model';
import { OrderService } from '../order.service';

/**
 * One row of /orders (Phase F5). Its own GET /api/orders/{id} fetch only fires once
 * this row is actually rendered — the parent defers rendering it until it scrolls
 * into the viewport (@defer (on viewport) in order-history.component.html), so a long
 * history doesn't fire a burst of simultaneous requests on page load.
 */
@Component({
  selector: 'app-order-history-row',
  standalone: true,
  imports: [CurrencyPipe, DatePipe, RouterLink],
  templateUrl: './order-history-row.component.html',
  styleUrl: './order-history-row.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrderHistoryRowComponent implements OnInit {
  readonly orderId = input.required<number>();

  private readonly orderService = inject(OrderService);

  // undefined = still loading, null = fetch failed (e.g. a stale/invalid id).
  private readonly orderSignal = signal<Order | null | undefined>(undefined);
  readonly order = this.orderSignal.asReadonly();

  ngOnInit(): void {
    this.orderService
      .getById(this.orderId())
      .pipe(catchError(() => of(null)))
      .subscribe(order => this.orderSignal.set(order));
  }
}
