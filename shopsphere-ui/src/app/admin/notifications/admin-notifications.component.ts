import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { EMPTY, catchError, interval, startWith, switchMap } from 'rxjs';

import { BlastResult, ExecutorType, SentNotification } from './notification-feed.model';
import { NotificationFeedService } from './notification-feed.service';

const POLL_INTERVAL_MS = 3000;

/**
 * Read-only observability into notification-service's choreography (backend
 * docs/adr/0023) — order-service has no idea this service exists, and there is no
 * "send order confirmation" endpoint for this screen to call, by design. This screen
 * only ever GETs the recent-sends log; the one button it has (marketing blast) is a
 * deliberate fan-out *benchmark* demo (docs/adr/0022), never a stand-in for the real
 * Kafka-driven customer-facing send. If a future change to this file ever adds a
 * button that triggers a customer notification directly, it has broken the point of
 * this screen.
 */
@Component({
  selector: 'app-admin-notifications',
  standalone: true,
  imports: [DatePipe, ReactiveFormsModule, MatButtonModule, MatFormFieldModule, MatInputModule, MatSelectModule, MatTableModule],
  templateUrl: './admin-notifications.component.html',
  styleUrl: './admin-notifications.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminNotificationsComponent {
  private readonly notificationFeedService = inject(NotificationFeedService);

  readonly displayedColumns = ['orderId', 'customerId', 'channel', 'sentAt'];

  // Polls for as long as this component is alive; toSignal unsubscribes automatically
  // on destroy (no manual cleanup needed — confirmed by reading @angular/core's own
  // toSignal implementation while building Phase F3/F4). A single failed poll skips
  // that tick rather than breaking the feed, same pattern as F4's OrderStatusComponent.
  readonly recentNotifications = toSignal(
    interval(POLL_INTERVAL_MS).pipe(
      startWith(0),
      switchMap(() => this.notificationFeedService.recent().pipe(catchError(() => EMPTY))),
    ),
    { initialValue: [] as SentNotification[] },
  );

  readonly blastForm = new FormGroup({
    subscriberCount: new FormControl(1000, {
      nonNullable: true,
      validators: [Validators.required, Validators.min(1), Validators.max(200_000)],
    }),
    executor: new FormControl<ExecutorType>('VIRTUAL', { nonNullable: true }),
  });

  readonly blasting = signal(false);
  readonly blastResult = signal<BlastResult | null>(null);

  runMarketingBlast(): void {
    if (this.blastForm.invalid || this.blasting()) {
      return;
    }

    this.blasting.set(true);
    this.blastResult.set(null);

    this.notificationFeedService.marketingBlast(this.blastForm.getRawValue()).subscribe({
      next: result => {
        this.blastResult.set(result);
        this.blasting.set(false);
      },
      error: () => this.blasting.set(false),
    });
  }
}
