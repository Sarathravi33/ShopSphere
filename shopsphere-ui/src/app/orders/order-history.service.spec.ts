import { TestBed } from '@angular/core/testing';

import { OrderHistoryService } from './order-history.service';

describe('OrderHistoryService', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({});
  });

  it('starts empty when localStorage has nothing for this customerId', () => {
    expect(TestBed.inject(OrderHistoryService).orderIds()).toEqual([]);
  });

  it('adds ids most-recent-first and persists them for a later instance to read back', () => {
    TestBed.inject(OrderHistoryService).addOrderId(1);
    TestBed.inject(OrderHistoryService).addOrderId(2);
    TestBed.inject(OrderHistoryService).addOrderId(3);

    expect(TestBed.inject(OrderHistoryService).orderIds()).toEqual([3, 2, 1]);

    // Simulates a page reload: a fresh service instance reading the same localStorage.
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({});
    expect(TestBed.inject(OrderHistoryService).orderIds()).toEqual([3, 2, 1]);
  });

  it('moves a re-added id to the front instead of duplicating it', () => {
    const service = TestBed.inject(OrderHistoryService);
    service.addOrderId(1);
    service.addOrderId(2);
    service.addOrderId(1);

    expect(service.orderIds()).toEqual([1, 2]);
  });

  it('has() reflects the current list', () => {
    const service = TestBed.inject(OrderHistoryService);
    expect(service.has(5)).toBeFalse();
    service.addOrderId(5);
    expect(service.has(5)).toBeTrue();
  });
});
