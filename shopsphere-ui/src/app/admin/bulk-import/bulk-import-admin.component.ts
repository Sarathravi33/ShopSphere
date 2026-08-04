import { DatePipe, CurrencyPipe } from '@angular/common';
import { HttpEventType } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';

import { ImportStats, StagedProductRow } from './bulk-import.model';
import { BulkImportService } from './bulk-import.service';

/**
 * Real upload progress (not a fake animated placeholder) via HttpClient's event
 * stream — see BulkImportService.upload's own comment and
 * ui-implementation-plan.md's Phase F7 senior-assessment bar.
 */
@Component({
  selector: 'app-bulk-import-admin',
  standalone: true,
  imports: [DatePipe, CurrencyPipe, MatButtonModule, MatProgressBarModule, MatTableModule],
  templateUrl: './bulk-import-admin.component.html',
  styleUrl: './bulk-import-admin.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BulkImportAdminComponent {
  private readonly bulkImportService = inject(BulkImportService);

  readonly displayedColumns = ['sku', 'name', 'category', 'price', 'stockQuantity', 'sourceFile', 'importedAt'];

  readonly selectedFile = signal<File | null>(null);
  readonly uploading = signal(false);
  // null = no upload in flight; 0-100 = real HttpEventType.UploadProgress percentage.
  readonly uploadProgress = signal<number | null>(null);
  readonly importStats = signal<ImportStats | null>(null);
  readonly stagedProducts = signal<StagedProductRow[]>([]);

  constructor() {
    this.refreshStagedProducts();
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.selectedFile.set(input.files?.[0] ?? null);
    this.importStats.set(null);
  }

  upload(): void {
    const file = this.selectedFile();
    if (!file || this.uploading()) {
      return;
    }

    this.uploading.set(true);
    this.uploadProgress.set(0);
    this.importStats.set(null);

    this.bulkImportService.upload(file).subscribe({
      next: event => {
        if (event.type === HttpEventType.UploadProgress && event.total) {
          this.uploadProgress.set(Math.round((100 * event.loaded) / event.total));
        } else if (event.type === HttpEventType.Response) {
          this.importStats.set(event.body ?? null);
          this.uploading.set(false);
          this.refreshStagedProducts();
        }
      },
      error: () => {
        this.uploading.set(false);
        this.uploadProgress.set(null);
      },
    });
  }

  private refreshStagedProducts(): void {
    this.bulkImportService.recentStagedProducts().subscribe(rows => this.stagedProducts.set(rows));
  }
}
