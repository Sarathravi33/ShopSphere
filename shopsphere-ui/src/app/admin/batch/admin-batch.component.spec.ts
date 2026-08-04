import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { AdminBatchComponent } from './admin-batch.component';

describe('AdminBatchComponent', () => {
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('explains a 409 (already-run date) inline, with a regenerate control, not a generic error', () => {
    const fixture = TestBed.createComponent(AdminBatchComponent);
    fixture.detectChanges();
    const component = fixture.componentInstance;

    component.runSettlement();

    httpMock
      .expectOne(r => r.method === 'POST' && r.url === '/batch-service/api/batch/settlement/run')
      .flush('already complete', { status: 409, statusText: 'Conflict' });

    expect(component.conflictMessage()).toContain('already ran');
  });

  it('clears any prior conflict message and loads results on a successful run', () => {
    const fixture = TestBed.createComponent(AdminBatchComponent);
    fixture.detectChanges();
    const component = fixture.componentInstance;
    const date = component.date();

    component.runSettlement();
    httpMock
      .expectOne(r => r.method === 'POST' && r.url === '/batch-service/api/batch/settlement/run')
      .flush({
        jobName: 'settlementJob',
        executionId: 1,
        status: 'COMPLETED',
        exitCode: 'COMPLETED',
        startTime: null,
        endTime: null,
      });

    expect(component.conflictMessage()).toBeNull();
    expect(component.lastRun()?.status).toBe('COMPLETED');

    httpMock.expectOne(r => r.method === 'GET' && r.url === `/batch-service/api/batch/settlement/${date}`).flush([]);
  });

  it('regenerateDate produces a different date and clears prior run state', () => {
    const fixture = TestBed.createComponent(AdminBatchComponent);
    fixture.detectChanges();
    const component = fixture.componentInstance;

    const firstDate = component.date();
    // Regenerating enough times all but guarantees a different value even though it's
    // randomly chosen — this asserts the mechanism actually changes the date, not that
    // any single call must differ (astronomically unlikely to collide 5 times running).
    let changed = false;
    for (let i = 0; i < 5 && !changed; i++) {
      component.regenerateDate();
      changed = component.date() !== firstDate;
    }

    expect(changed).toBeTrue();
    expect(component.lastRun()).toBeNull();
    expect(component.conflictMessage()).toBeNull();
  });
});
