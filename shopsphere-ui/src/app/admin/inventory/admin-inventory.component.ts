import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';

import { ApiError } from '../../core/http/api-error';
import { InventoryItem } from './inventory.model';
import { InventoryService } from './inventory.service';

/**
 * Search-by-sku, create, decrement, and release — all Reactive Forms, all against the
 * real inventory-service endpoints (no mocking). The decrement form's 429 case gets
 * its own specific, explained inline message (see contentionMessage below) — a real,
 * expected outcome of SkuAdmissionGate's load-shedding design (backend docs/adr/0010),
 * not a bug to fold into the generic infrastructure-error toast.
 */
@Component({
  selector: 'app-admin-inventory',
  standalone: true,
  imports: [ReactiveFormsModule, MatButtonModule, MatFormFieldModule, MatInputModule, MatProgressSpinnerModule],
  templateUrl: './admin-inventory.component.html',
  styleUrl: './admin-inventory.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminInventoryComponent {
  private readonly inventoryService = inject(InventoryService);

  readonly searchForm = new FormGroup({
    sku: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
  });

  readonly createForm = new FormGroup({
    sku: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    initialQuantity: new FormControl(0, { nonNullable: true, validators: [Validators.required, Validators.min(0)] }),
  });

  readonly decrementForm = new FormGroup({
    quantity: new FormControl(1, { nonNullable: true, validators: [Validators.required, Validators.min(1)] }),
  });

  readonly releaseForm = new FormGroup({
    quantity: new FormControl(1, { nonNullable: true, validators: [Validators.required, Validators.min(1)] }),
  });

  readonly currentItem = signal<InventoryItem | null>(null);
  readonly notFoundSku = signal<string | null>(null);
  readonly busy = signal(false);

  // Set only for a 429 on decrement — every other failure (404/409/infra) is already
  // handled by core/interceptors/error-normalization.interceptor.ts's generic toast.
  readonly contentionMessage = signal<string | null>(null);

  search(): void {
    if (this.searchForm.invalid) {
      return;
    }
    const sku = this.searchForm.getRawValue().sku.trim();
    this.busy.set(true);
    this.notFoundSku.set(null);

    this.inventoryService.getBySku(sku).subscribe({
      next: item => {
        this.currentItem.set(item);
        this.busy.set(false);
      },
      error: () => {
        this.currentItem.set(null);
        this.notFoundSku.set(sku);
        this.busy.set(false);
      },
    });
  }

  create(): void {
    if (this.createForm.invalid) {
      return;
    }
    const { sku, initialQuantity } = this.createForm.getRawValue();
    this.busy.set(true);

    this.inventoryService.create(sku.trim(), initialQuantity).subscribe({
      next: item => {
        this.currentItem.set(item);
        this.notFoundSku.set(null);
        this.busy.set(false);
        this.createForm.reset({ sku: '', initialQuantity: 0 });
      },
      // A 409 (sku already exists) is already toasted (business category) — nothing
      // further to render here.
      error: () => this.busy.set(false),
    });
  }

  decrement(): void {
    const item = this.currentItem();
    if (!item || this.decrementForm.invalid) {
      return;
    }
    this.runDecrement(item.sku, this.decrementForm.getRawValue().quantity);
  }

  retryDecrement(): void {
    const item = this.currentItem();
    if (!item) {
      return;
    }
    this.runDecrement(item.sku, this.decrementForm.getRawValue().quantity);
  }

  release(): void {
    const item = this.currentItem();
    if (!item || this.releaseForm.invalid) {
      return;
    }
    const quantity = this.releaseForm.getRawValue().quantity;
    this.busy.set(true);

    this.inventoryService.release(item.sku, quantity).subscribe({
      next: updated => {
        this.currentItem.set(updated);
        this.busy.set(false);
      },
      error: () => this.busy.set(false),
    });
  }

  private runDecrement(sku: string, quantity: number): void {
    this.busy.set(true);
    this.contentionMessage.set(null);

    this.inventoryService.decrement(sku, quantity).subscribe({
      next: item => {
        this.currentItem.set(item);
        this.busy.set(false);
      },
      error: (apiError: ApiError) => {
        this.busy.set(false);
        if (apiError.status === 429) {
          this.contentionMessage.set(
            'High contention on this SKU right now (SkuAdmissionGate) — this is expected under load, not an error. Try again.',
          );
        }
        // Every other status (404/409/502/503) is already handled by the generic
        // error taxonomy/toast — nothing further to do here.
      },
    });
  }
}
