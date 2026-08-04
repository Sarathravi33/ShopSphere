import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed, fakeAsync, tick } from '@angular/core/testing';

import { CartService } from '../../cart/cart.service';
import { EnrichedCartService } from '../../cart/enriched-cart.service';
import { PricingQuoteComponent } from './pricing-quote.component';

describe('PricingQuoteComponent', () => {
  let httpMock: HttpTestingController;
  let cartId: string;

  /** Seeds CartService + EnrichedCartService with one fully-resolved (sku -> product) line item. */
  function seedCartWithOneItem(sku: string, quantity: number, price: number): void {
    TestBed.inject(CartService);
    TestBed.inject(EnrichedCartService); // force creation now, before any flushEffects()

    const initialReq = httpMock.expectOne(
      req => req.method === 'GET' && req.url.startsWith('/cart-service/api/carts/'),
    );
    cartId = initialReq.request.url.split('/').pop()!;
    initialReq.flush({ cartId, items: { [sku]: quantity } });

    TestBed.flushEffects(); // EnrichedCartService's effect notices the sku and fetches it (no debounce on getBySku)
    httpMock
      .expectOne(req => req.method === 'GET' && req.url === `/catalog-service/api/products/${sku}`)
      .flush({
        id: 1,
        sku,
        name: 'Test product',
        description: '',
        category: 'test',
        price,
        stockQuantity: 10,
        inStock: true,
      });
  }

  /**
   * ProductService (F1) is the same root singleton EnrichedCartService uses for
   * getBySku — it also runs its own unrelated default-filters catalog search through
   * a debounceTime(300) pipeline, purely as a side effect of the service existing.
   * That request only actually reaches the HTTP layer once 300ms of virtual time has
   * elapsed (same debounce every tick(300) in these tests also satisfies), so it must
   * be drained after each tick(300), not right after flushEffects().
   */
  function drainProductServiceDefaultSearch(): void {
    httpMock
      .match(req => req.method === 'GET' && req.url === '/catalog-service/api/products')
      .forEach(req => req.flush({ items: [], nextCursor: null, hasMore: false }));
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('does not request a quote while the discount value is required but missing', fakeAsync(() => {
    seedCartWithOneItem('SKU-1', 2, 10);

    const fixture = TestBed.createComponent(PricingQuoteComponent);
    // fixture.detectChanges() (not TestBed.flushEffects() alone) is required here: a
    // component-scoped effect() — which is what toObservable(this.enrichedCart...)
    // creates as a field initializer on PricingQuoteComponent — is flushed as part of
    // that component's own change-detection cycle, not by TestBed.flushEffects()
    // (which only reaches root/service-scoped effects, e.g. ProductService's and
    // EnrichedCartService's). Confirmed by instrumenting each source observable with a
    // tap(console.warn) while writing this test: cartLineItems$/cartResolved$ never
    // emitted at all until detectChanges() was added, even though formValue$ (a plain
    // RxJS stream, no effect involved) always did.
    fixture.detectChanges();
    tick(300);
    drainProductServiceDefaultSearch();

    // The initial default-form (NONE, no add-ons) request — always valid, drain it.
    httpMock.expectOne(r => r.method === 'POST' && r.url === '/pricing-service/api/pricing/quote').flush({
      subtotal: 20,
      discount: 0,
      afterDiscount: 20,
      addOns: [],
      total: 20,
    });

    // A plain FormControl change flows through formValue$ (ordinary RxJS valueChanges),
    // not a signal/effect — no flushEffects() needed here, only time for the debounce.
    fixture.componentInstance.form.controls.discountType.setValue('PERCENTAGE');
    tick(300);
    drainProductServiceDefaultSearch();

    expect(fixture.componentInstance.form.hasError('discountValueRequired')).toBeTrue();
    httpMock.expectNone(r => r.method === 'POST' && r.url === '/pricing-service/api/pricing/quote');
  }));

  it('requests a quote once the form is valid, with lineItems derived from the real cart + product data', fakeAsync(() => {
    seedCartWithOneItem('SKU-1', 2, 10);

    const fixture = TestBed.createComponent(PricingQuoteComponent);
    fixture.detectChanges();
    tick(300);
    drainProductServiceDefaultSearch();

    const req = httpMock.expectOne(r => r.method === 'POST' && r.url === '/pricing-service/api/pricing/quote');
    expect(req.request.body).toEqual({
      lineItems: [{ productId: 'SKU-1', unitPrice: 10, quantity: 2 }],
      discountType: 'NONE',
      discountValue: null,
      addOns: [],
    });

    req.flush({ subtotal: 20, discount: 0, afterDiscount: 20, addOns: [], total: 20 });
    expect(fixture.componentInstance.quote()?.total).toBe(20);
  }));

  it('cancels a stale in-flight quote request when the form changes again before it resolves', fakeAsync(() => {
    seedCartWithOneItem('SKU-1', 1, 5);

    const fixture = TestBed.createComponent(PricingQuoteComponent);
    fixture.detectChanges();
    tick(300);
    drainProductServiceDefaultSearch();

    // The default (NONE, no add-ons) request — deliberately left unresolved.
    const firstReq = httpMock.expectOne(r => r.method === 'POST' && r.url === '/pricing-service/api/pricing/quote');

    fixture.componentInstance.form.controls.giftWrap.setValue(true);
    tick(300);
    drainProductServiceDefaultSearch();

    expect(firstReq.cancelled)
      .withContext('switchMap should have unsubscribed from the stale default-form request')
      .toBeTrue();

    const secondReq = httpMock.expectOne(r => r.method === 'POST' && r.url === '/pricing-service/api/pricing/quote');
    expect(secondReq.request.body.addOns).toEqual(['GIFT_WRAP']);
    secondReq.flush({
      subtotal: 5,
      discount: 0,
      afterDiscount: 5,
      addOns: [{ description: 'Gift wrap', fee: 3.99 }],
      total: 8.99,
    });
  }));
});
