import { CurrencyPipe, DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatInputModule } from '@angular/material/input';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatTableModule } from '@angular/material/table';
import { Observable } from 'rxjs';

import { ApiError } from '../../core/http/api-error';
import { JobRunSummary, SettlementRow } from './batch.model';
import { BatchService } from './batch.service';
import { generateFreshSettlementDate } from './fresh-settlement-date';

/**
 * Manual triggers for the three batch Jobs, mirroring BatchController's own three
 * REST endpoints exactly — the real production trigger is a Kafka EndOfDayEvent
 * (backend docs/adr/0027); this page is the same demonstration/testing surface the
 * backend's own manual endpoints exist for.
 */
@Component({
  selector: 'app-admin-batch',
  standalone: true,
  imports: [CurrencyPipe, DatePipe, FormsModule, MatButtonModule, MatFormFieldModule, MatInputModule, MatTableModule],
  templateUrl: './admin-batch.component.html',
  styleUrl: './admin-batch.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminBatchComponent {
  private readonly batchService = inject(BatchService);

  readonly displayedColumns = [
    'order_id',
    'customer_id',
    'items_subtotal',
    'tax_amount',
    'total_settled',
    'settlement_run',
    'settled_at',
  ];

  readonly date = signal(generateFreshSettlementDate());
  readonly running = signal(false);
  readonly lastRun = signal<JobRunSummary | null>(null);
  readonly settlementRows = signal<SettlementRow[]>([]);

  // Set only for a 409 (JobInstanceAlreadyCompleteException/AlreadyRunning) on a
  // settlement trigger — every other failure is already handled by the generic
  // error taxonomy/toast.
  readonly conflictMessage = signal<string | null>(null);

  onDateChange(value: string): void {
    this.date.set(value);
    this.conflictMessage.set(null);
  }

  regenerateDate(): void {
    this.date.set(generateFreshSettlementDate());
    this.conflictMessage.set(null);
    this.lastRun.set(null);
    this.settlementRows.set([]);
  }

  runSettlement(): void {
    this.trigger(this.batchService.runSettlement(this.date()));
  }

  runPartitionedSettlement(): void {
    this.trigger(this.batchService.runPartitionedSettlement(this.date()));
  }

  runPriceUpdate(): void {
    this.running.set(true);
    this.batchService.runPriceUpdate().subscribe({
      next: summary => {
        this.lastRun.set(summary);
        this.running.set(false);
      },
      error: () => this.running.set(false),
    });
  }

  loadResults(): void {
    this.batchService.settlementForDate(this.date()).subscribe(rows => this.settlementRows.set(rows));
  }

  private trigger(call: Observable<JobRunSummary>): void {
    this.running.set(true);
    this.conflictMessage.set(null);

    call.subscribe({
      next: summary => {
        this.lastRun.set(summary);
        this.running.set(false);
        this.loadResults();
      },
      error: (apiError: ApiError) => {
        this.running.set(false);
        if (apiError.status === 409) {
          this.conflictMessage.set(
            `Settlement for ${this.date()} already ran (or is currently running) — Spring Batch correctly ` +
              'refuses to redo completed work, per backend docs/adr/0026. Try a different date.',
          );
        }
      },
    });
  }
}
