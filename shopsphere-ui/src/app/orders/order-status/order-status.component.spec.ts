import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed, discardPeriodicTasks, fakeAsync, tick } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { of } from 'rxjs';

import { Order, OrderStatus } from '../order.model';
import { OrderStatusComponent } from './order-status.component';

function orderAt(status: OrderStatus): Order {
  return {
    id: 42,
    customerId: 'customer-1',
    status,
    totalAmount: 39.98,
    expedited: false,
    createdAt: '2026-01-01T00:00:00Z',
    items: [],
  };
}

describe('OrderStatusComponent', () => {
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ id: '42' })) } },
      ],
    });
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it(
    'stops polling once the order reaches a terminal status, per docs/adr/0030',
    fakeAsync(() => {
      const fixture = TestBed.createComponent(OrderStatusComponent);
      fixture.detectChanges();

      // startWith(0) fires the first poll immediately, no tick needed.
      httpMock.expectOne('/order-service/api/orders/42').flush(orderAt('PAYMENT_CHARGED'));
      expect(fixture.componentInstance.order()?.status).toBe('PAYMENT_CHARGED');

      tick(1500);
      httpMock.expectOne('/order-service/api/orders/42').flush(orderAt('SHIPMENT_CREATED'));

      tick(1500);
      httpMock.expectOne('/order-service/api/orders/42').flush(orderAt('COMPLETED'));
      expect(fixture.componentInstance.order()?.status).toBe('COMPLETED');

      // The actual claim under test: once terminal, no further poll is EVER issued —
      // not "eventually stops," genuinely never again, however long we wait.
      tick(1500 * 5);
      httpMock.expectNone('/order-service/api/orders/42');

      discardPeriodicTasks();
    }),
  );

  it(
    'settles to CANCELLED without ever reaching COMPLETED, and stops polling there too',
    fakeAsync(() => {
      const fixture = TestBed.createComponent(OrderStatusComponent);
      fixture.detectChanges();

      httpMock.expectOne('/order-service/api/orders/42').flush(orderAt('PAYMENT_CHARGED'));

      tick(1500);
      httpMock.expectOne('/order-service/api/orders/42').flush(orderAt('COMPENSATING'));

      tick(1500);
      httpMock.expectOne('/order-service/api/orders/42').flush(orderAt('CANCELLED'));
      expect(fixture.componentInstance.order()?.status).toBe('CANCELLED');

      tick(1500 * 5);
      httpMock.expectNone('/order-service/api/orders/42');

      discardPeriodicTasks();
    }),
  );

  it(
    'skips a single failed poll rather than breaking the whole loop',
    fakeAsync(() => {
      const fixture = TestBed.createComponent(OrderStatusComponent);
      fixture.detectChanges();

      httpMock.expectOne('/order-service/api/orders/42').flush(orderAt('PAYMENT_CHARGED'));

      tick(1500);
      httpMock.expectOne('/order-service/api/orders/42').flush('boom', { status: 500, statusText: 'Server Error' });
      // The signal keeps its last known-good value rather than throwing.
      expect(fixture.componentInstance.order()?.status).toBe('PAYMENT_CHARGED');

      tick(1500);
      httpMock.expectOne('/order-service/api/orders/42').flush(orderAt('COMPLETED'));
      expect(fixture.componentInstance.order()?.status).toBe('COMPLETED');

      tick(1500 * 3);
      httpMock.expectNone('/order-service/api/orders/42');

      discardPeriodicTasks();
    }),
  );
});
