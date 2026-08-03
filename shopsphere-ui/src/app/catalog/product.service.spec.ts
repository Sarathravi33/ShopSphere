import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed, fakeAsync, tick } from '@angular/core/testing';

import { ProductService } from './product.service';

const EMPTY_PAGE = { items: [], nextCursor: null, hasMore: false };

describe('ProductService', () => {
  let service: ProductService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(ProductService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it(
    'cancels the previous in-flight request when the filter changes again before it resolves',
    fakeAsync(() => {
      // Initial load with the default (empty) filters — flush it out of the way so it
      // doesn't interfere with the assertions below.
      TestBed.flushEffects();
      tick(300);
      httpMock.expectOne(req => req.url === '/catalog-service/api/products').flush(EMPTY_PAGE);

      service.setCategory('electro');
      TestBed.flushEffects();
      tick(300);
      const firstRequest = httpMock.expectOne(req => req.params.get('category') === 'electro');
      // Deliberately not flushed: this request is still "in flight" when the next
      // filter change below arrives, which is exactly the scenario switchMap exists
      // to handle (per ui-implementation-plan.md's F1 senior-assessment bar: does
      // typing quickly cancel the previous in-flight request, not race it?).

      service.setCategory('electronics');
      TestBed.flushEffects();
      tick(300);

      expect(firstRequest.cancelled)
        .withContext('switchMap should have unsubscribed from the stale "electro" request')
        .toBeTrue();

      const secondRequest = httpMock.expectOne(req => req.params.get('category') === 'electronics');
      secondRequest.flush(EMPTY_PAGE);

      expect(service.products()).toEqual([]);
    }),
  );

  it(
    'does not issue a second request for filter changes collapsed within one debounce window',
    fakeAsync(() => {
      TestBed.flushEffects();
      tick(300);
      httpMock.expectOne(req => req.url === '/catalog-service/api/products').flush(EMPTY_PAGE);

      service.setCategory('e');
      TestBed.flushEffects();
      tick(100);
      service.setCategory('el');
      TestBed.flushEffects();
      tick(100);
      service.setCategory('electronics');
      TestBed.flushEffects();
      tick(300);

      // Only the final, settled value should ever reach the HTTP layer — debounceTime
      // means 'e' and 'el' never turn into requests at all, not even cancelled ones.
      const onlyRequest = httpMock.expectOne(req => req.url === '/catalog-service/api/products' && req.params.get('cursor') === null);
      expect(onlyRequest.request.params.get('category')).toBe('electronics');
      onlyRequest.flush(EMPTY_PAGE);
    }),
  );
});
