import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { CartService } from './cart.service';

describe('CartService', () => {
  let service: CartService;
  let httpMock: HttpTestingController;
  let cartId: string;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(CartService);
    httpMock = TestBed.inject(HttpTestingController);

    // Flush the constructor's initial refresh() so it doesn't interfere with the
    // assertions below; grab the real cartId (the pseudo-customerId) it used.
    const initialReq = httpMock.expectOne(
      req => req.method === 'GET' && req.url.startsWith('/cart-service/api/carts/'),
    );
    cartId = initialReq.request.url.split('/').pop()!;
    initialReq.flush({ cartId, items: {} });
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('reflects an added item immediately (optimistic), then reconciles with the real server response', () => {
    service.addItem('SKU-1', 2);

    // Optimistic: visible before any HTTP response arrives.
    expect(service.cart().items['SKU-1']).toBe(2);

    const req = httpMock.expectOne(
      r => r.method === 'POST' && r.url === `/cart-service/api/carts/${cartId}/items`,
    );
    expect(req.request.body).toEqual({ productId: 'SKU-1', quantity: 2 });

    // A different real merge result than the optimistic guess, so this assertion can
    // only pass if reconciliation genuinely replaces the optimistic value.
    req.flush({ cartId, items: { 'SKU-1': 5 } });

    expect(service.cart().items['SKU-1']).toBe(5);
  });

  it('rolls back to the prior snapshot if the add-item call fails', () => {
    service.addItem('SKU-1', 1);
    httpMock.expectOne(r => r.method === 'POST').flush({ cartId, items: { 'SKU-1': 1 } });
    expect(service.cart().items['SKU-1']).toBe(1);

    service.addItem('SKU-2', 3);
    expect(service.cart().items['SKU-2']).toBe(3); // optimistic

    httpMock
      .expectOne(r => r.method === 'POST' && r.url === `/cart-service/api/carts/${cartId}/items`)
      .flush('boom', { status: 500, statusText: 'Server Error' });

    // Rolled back to the exact prior snapshot: SKU-2's optimistic add never happened,
    // SKU-1 (added before it) is untouched.
    expect(service.cart().items['SKU-2']).toBeUndefined();
    expect(service.cart().items['SKU-1']).toBe(1);
  });

  it('decrementing calls remove-then-re-add (no backend decrement primitive exists), rolling back to the FULL prior snapshot if the re-add fails', () => {
    service.addItem('SKU-1', 3);
    httpMock.expectOne(r => r.method === 'POST').flush({ cartId, items: { 'SKU-1': 3 } });

    service.decrementItem('SKU-1');
    expect(service.cart().items['SKU-1']).toBe(2); // optimistic

    httpMock
      .expectOne(r => r.method === 'DELETE' && r.url === `/cart-service/api/carts/${cartId}/items/SKU-1`)
      .flush({ cartId, items: {} });

    const reAddReq = httpMock.expectOne(
      r => r.method === 'POST' && r.url === `/cart-service/api/carts/${cartId}/items`,
    );
    expect(reAddReq.request.body).toEqual({ productId: 'SKU-1', quantity: 2 });
    reAddReq.flush('boom', { status: 500, statusText: 'Server Error' });

    // Rolled back to the full prior snapshot (quantity 3) — not "just add 1 back",
    // which matters once more than one field could have changed between the two calls.
    expect(service.cart().items['SKU-1']).toBe(3);
  });

  it('decrementing from quantity 1 removes the item outright — a single DELETE, not remove-then-re-add-zero', () => {
    service.addItem('SKU-1', 1);
    httpMock.expectOne(r => r.method === 'POST').flush({ cartId, items: { 'SKU-1': 1 } });

    service.decrementItem('SKU-1');

    httpMock
      .expectOne(r => r.method === 'DELETE' && r.url === `/cart-service/api/carts/${cartId}/items/SKU-1`)
      .flush({ cartId, items: {} });

    // afterEach's httpMock.verify() proves no extra POST was ever issued for this case.
    expect(service.cart().items['SKU-1']).toBeUndefined();
  });
});
