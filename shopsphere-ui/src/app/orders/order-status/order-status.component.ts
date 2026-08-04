import { CurrencyPipe, DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { EMPTY, catchError, interval, map, startWith, switchMap, takeWhile } from 'rxjs';

import { isTerminalOrderStatus } from '../order.model';
import { OrderService } from '../order.service';

const POLL_INTERVAL_MS = 1500;

/**
 * Polls GET /api/orders/{id} until the Saga reaches a terminal status
 * (COMPLETED/CANCELLED), per docs/adr/0030. interval + switchMap means each new
 * route param cancels any previous polling loop (no leaked poller from a prior order
 * id); takeWhile(..., true) means the poll for THIS id stops the moment a terminal
 * status arrives, emitting that final value once rather than polling forever.
 */
@Component({
  selector: 'app-order-status',
  standalone: true,
  imports: [CurrencyPipe, DatePipe, RouterLink, MatButtonModule, MatCardModule, MatProgressSpinnerModule],
  templateUrl: './order-status.component.html',
  styleUrl: './order-status.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrderStatusComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly orderService = inject(OrderService);

  readonly order = toSignal(
    this.route.paramMap.pipe(
      map(params => Number(params.get('id'))),
      switchMap(id =>
        interval(POLL_INTERVAL_MS).pipe(
          startWith(0),
          // A single failed poll (transient network blip) shouldn't kill the whole
          // polling loop — skip that tick's emission and try again next interval.
          switchMap(() => this.orderService.getById(id).pipe(catchError(() => EMPTY))),
          takeWhile(order => !isTerminalOrderStatus(order.status), true),
        ),
      ),
    ),
    { initialValue: null },
  );
}
