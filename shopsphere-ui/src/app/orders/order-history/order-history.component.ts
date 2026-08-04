import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { OrderHistoryRowComponent } from '../order-history-row/order-history-row.component';
import { OrderHistoryService } from '../order-history.service';

@Component({
  selector: 'app-order-history',
  standalone: true,
  imports: [RouterLink, OrderHistoryRowComponent],
  templateUrl: './order-history.component.html',
  styleUrl: './order-history.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrderHistoryComponent {
  private readonly orderHistoryService = inject(OrderHistoryService);

  readonly orderIds = this.orderHistoryService.orderIds;
}
