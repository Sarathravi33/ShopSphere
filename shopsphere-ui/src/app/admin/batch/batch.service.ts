import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { JobRunSummary, SettlementRow } from './batch.model';

/**
 * No catchError anywhere here — BatchAdminComponent needs the real ApiError to
 * distinguish a 409 (JobInstanceAlreadyCompleteException/JobExecutionAlreadyRunningException
 * — Spring Batch correctly refusing to redo completed work, per backend docs/adr/0026)
 * from a genuine failure.
 */
@Injectable({ providedIn: 'root' })
export class BatchService {
  private readonly http = inject(HttpClient);

  runSettlement(date: string): Observable<JobRunSummary> {
    return this.http.post<JobRunSummary>(
      '/batch-service/api/batch/settlement/run',
      null,
      { params: new HttpParams().set('date', date) },
    );
  }

  runPartitionedSettlement(date: string): Observable<JobRunSummary> {
    return this.http.post<JobRunSummary>(
      '/batch-service/api/batch/settlement/run-partitioned',
      null,
      { params: new HttpParams().set('date', date) },
    );
  }

  runPriceUpdate(): Observable<JobRunSummary> {
    return this.http.post<JobRunSummary>('/batch-service/api/batch/price-update/run', null);
  }

  settlementForDate(date: string): Observable<SettlementRow[]> {
    return this.http.get<SettlementRow[]>(`/batch-service/api/batch/settlement/${encodeURIComponent(date)}`);
  }
}
