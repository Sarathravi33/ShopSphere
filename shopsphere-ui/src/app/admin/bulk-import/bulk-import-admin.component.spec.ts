import { HttpEventType, HttpProgressEvent, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { BulkImportAdminComponent } from './bulk-import-admin.component';

describe('BulkImportAdminComponent', () => {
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

  function createAndDrainInitialLoad() {
    const fixture = TestBed.createComponent(BulkImportAdminComponent);
    fixture.detectChanges();
    httpMock
      .expectOne(req => req.url === '/bulk-import-service/api/bulk-import/staged-products')
      .flush([]);
    return fixture;
  }

  it('tracks real HttpEventType.UploadProgress events, not a fake animated placeholder', () => {
    const fixture = createAndDrainInitialLoad();
    const component = fixture.componentInstance;

    const file = new File(['sku,name\nSKU-1,Test'], 'products.csv', { type: 'text/csv' });
    component.onFileSelected({ target: { files: [file] } } as unknown as Event);
    component.upload();

    const req = httpMock.expectOne(r => r.url === '/bulk-import-service/api/bulk-import/products');
    // reportProgress: true is what makes intermediate progress events possible at all
    // — the default subscribe() shape only ever reports done-or-failed.
    expect(req.request.reportProgress).toBeTrue();
    expect(req.request.body instanceof FormData).toBeTrue();

    req.event({ type: HttpEventType.UploadProgress, loaded: 50, total: 200 } as HttpProgressEvent);
    expect(component.uploadProgress()).toBe(25);

    req.event({ type: HttpEventType.UploadProgress, loaded: 150, total: 200 } as HttpProgressEvent);
    expect(component.uploadProgress()).toBe(75);

    req.flush({ rowsRead: 1, rowsImported: 1, rowsSkipped: 0, elapsedMillis: 5 });
    expect(component.importStats()?.rowsImported).toBe(1);

    // Uploading successfully refreshes the staged-products table.
    httpMock
      .expectOne(req => req.url === '/bulk-import-service/api/bulk-import/staged-products')
      .flush([
        {
          id: 1,
          sku: 'SKU-1',
          name: 'Test',
          category: 'x',
          price: 1,
          stockQuantity: 1,
          sourceFile: 'products.csv',
          importedAt: '2026-01-01T00:00:00Z',
        },
      ]);
    expect(component.stagedProducts().length).toBe(1);
  });

  it('resets progress without touching importStats on a failed upload', () => {
    const fixture = createAndDrainInitialLoad();
    const component = fixture.componentInstance;

    const file = new File(['bad'], 'bad.csv', { type: 'text/csv' });
    component.onFileSelected({ target: { files: [file] } } as unknown as Event);
    component.upload();

    httpMock
      .expectOne(r => r.url === '/bulk-import-service/api/bulk-import/products')
      .flush('bad file', { status: 400, statusText: 'Bad Request' });

    expect(component.uploadProgress()).toBeNull();
    expect(component.importStats()).toBeNull();
  });
});
