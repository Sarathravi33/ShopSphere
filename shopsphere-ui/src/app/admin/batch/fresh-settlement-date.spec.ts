import { generateFreshSettlementDate } from './fresh-settlement-date';

describe('generateFreshSettlementDate', () => {
  it('produces a YYYY-MM-DD date parseable by LocalDate.parse-equivalent format', () => {
    const date = generateFreshSettlementDate();
    expect(date).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    expect(Number.isNaN(new Date(date).getTime())).toBeFalse();
  });

  it('produces a date in the past, not today or the future', () => {
    const date = generateFreshSettlementDate();
    const today = new Date().toISOString().slice(0, 10);
    expect(date < today).toBeTrue();
  });

  it('is randomized across calls (not a fixed constant)', () => {
    const dates = new Set(Array.from({ length: 10 }, () => generateFreshSettlementDate()));
    // 10 draws from a ~1000-day range landing on the exact same date every time would
    // be a real bug (a non-random or badly-seeded generator), not bad luck.
    expect(dates.size).toBeGreaterThan(1);
  });
});
