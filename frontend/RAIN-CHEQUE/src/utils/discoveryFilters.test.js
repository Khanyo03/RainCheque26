import { describe, it, expect } from 'vitest';
import {
  EMPTY_FILTERS,
  describeFilters,
  endOfLocalDay,
  formatDateRange,
  hasActiveFilters,
  isInvalidRange,
  parseDateInput,
  startOfLocalDay,
  toQueryFilters,
} from './discoveryFilters';

// Checked against local Date construction, so the tests hold in any machine time zone.
describe('discoveryFilters', () => {
  it('converts "from" to the start of the local day and "to" to the end of the local day', () => {
    const q = toQueryFilters({ category: '', fromDate: '2030-12-20', toDate: '2030-12-22' });
    expect(q).toEqual({
      from: new Date(2030, 11, 20, 0, 0, 0, 0).toISOString(),
      to: new Date(2030, 11, 22, 23, 59, 59, 999).toISOString(),
    });
  });

  it('includes the category exactly as given', () => {
    expect(toQueryFilters({ category: 'Music', fromDate: '', toDate: '' })).toEqual({ category: 'Music' });
  });

  it('omits empty and invalid values', () => {
    expect(toQueryFilters(EMPTY_FILTERS)).toEqual({});
    expect(toQueryFilters({ category: '  ', fromDate: 'nope', toDate: '2030-02-30' })).toEqual({});
    expect(toQueryFilters({ fromDate: '2030-01-05' })).toEqual({ from: new Date(2030, 0, 5).toISOString() });
  });

  it('detects an invalid range only when both dates are set and from > to', () => {
    expect(isInvalidRange({ fromDate: '2030-12-23', toDate: '2030-12-22' })).toBe(true);
    expect(isInvalidRange({ fromDate: '2030-12-22', toDate: '2030-12-22' })).toBe(false);
    expect(isInvalidRange({ fromDate: '2030-12-23', toDate: '' })).toBe(false);
    expect(isInvalidRange({ fromDate: '', toDate: '2030-12-22' })).toBe(false);
  });

  it('reports whether any filter is active', () => {
    expect(hasActiveFilters(EMPTY_FILTERS)).toBe(false);
    expect(hasActiveFilters({ ...EMPTY_FILTERS, category: 'Music' })).toBe(true);
    expect(hasActiveFilters({ ...EMPTY_FILTERS, toDate: '2030-01-01' })).toBe(true);
  });

  it('describes the active filters for the summary', () => {
    expect(describeFilters({ category: 'Music', fromDate: '2030-12-20', toDate: '2030-12-22' })).toBe('Music · 20–22 Dec');
    expect(describeFilters(EMPTY_FILTERS)).toBe('');
    expect(formatDateRange('2030-12-30', '2031-01-02')).toBe('30 Dec 2030 – 2 Jan 2031');
    expect(formatDateRange('2030-11-30', '2030-12-02')).toBe('30 Nov – 2 Dec');
    expect(formatDateRange('2030-12-20', '2030-12-20')).toBe('20 Dec');
    expect(formatDateRange('2030-12-20', '')).toBe('From 20 Dec');
    expect(formatDateRange('', '2030-12-22')).toBe('Until 22 Dec');
  });

  // Includes typical DST-transition days and a leap day.
  it.each(['2030-03-10', '2030-03-31', '2030-10-27', '2030-11-03', '2028-02-29', '2030-01-01', '2030-12-31'])(
    'start and end of %s fall on that local day, start before end',
    (s) => {
      const p = parseDateInput(s);
      const start = startOfLocalDay(s);
      const end = endOfLocalDay(s);
      expect(start.getTime()).toBeLessThan(end.getTime());
      for (const d of [start, end]) {
        expect([d.getFullYear(), d.getMonth(), d.getDate()]).toEqual([p.y, p.m, p.d]);
      }
    }
  );
});
