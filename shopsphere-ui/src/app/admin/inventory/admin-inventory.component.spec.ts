import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { AdminInventoryComponent } from './admin-inventory.component';

describe('AdminInventoryComponent', () => {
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

  function createWithItem(sku: string, availableQuantity: number): ComponentFixture<AdminInventoryComponent> {
    const fixture = TestBed.createComponent(AdminInventoryComponent);
    fixture.detectChanges();

    fixture.componentInstance.searchForm.controls.sku.setValue(sku);
    fixture.componentInstance.search();
    httpMock.expectOne(`/inventory-service/api/inventory/${sku}`).flush({ sku, availableQuantity });

    return fixture;
  }

  it('shows a specific, retry-able message for a 429 on decrement — not the generic error path', () => {
    const fixture = createWithItem('SKU-1', 10);
    const component = fixture.componentInstance;

    component.decrementForm.controls.quantity.setValue(2);
    component.decrement();

    httpMock
      .expectOne('/inventory-service/api/inventory/SKU-1/decrement')
      .flush('too many requests', { status: 429, statusText: 'Too Many Requests' });

    expect(component.contentionMessage()).toContain('High contention');
    // The item itself is untouched by the rejected attempt.
    expect(component.currentItem()?.availableQuantity).toBe(10);

    component.retryDecrement();
    httpMock
      .expectOne('/inventory-service/api/inventory/SKU-1/decrement')
      .flush({ sku: 'SKU-1', availableQuantity: 8 });

    expect(component.currentItem()?.availableQuantity).toBe(8);
    expect(component.contentionMessage()).toBeNull();
  });

  it('does not set the 429-specific contention message for a different failure (e.g. insufficient stock)', () => {
    const fixture = createWithItem('SKU-2', 1);
    const component = fixture.componentInstance;

    component.decrementForm.controls.quantity.setValue(5);
    component.decrement();

    httpMock
      .expectOne('/inventory-service/api/inventory/SKU-2/decrement')
      .flush('insufficient stock', { status: 409, statusText: 'Conflict' });

    expect(component.contentionMessage()).toBeNull();
  });

  it('search shows a not-found state for a sku with no stock count, without touching currentItem', () => {
    const fixture = TestBed.createComponent(AdminInventoryComponent);
    fixture.detectChanges();

    fixture.componentInstance.searchForm.controls.sku.setValue('NOPE');
    fixture.componentInstance.search();

    httpMock
      .expectOne('/inventory-service/api/inventory/NOPE')
      .flush('not found', { status: 404, statusText: 'Not Found' });

    expect(fixture.componentInstance.notFoundSku()).toBe('NOPE');
    expect(fixture.componentInstance.currentItem()).toBeNull();
  });
});
