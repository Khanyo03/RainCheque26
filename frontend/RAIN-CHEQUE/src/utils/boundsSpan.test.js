import { exceedsMaxSpan, lngSpan, latSpan, pointInBounds, sameBounds } from './boundsSpan';

describe('pointInBounds', () => {
  const box = { north: -25, south: -27, east: 29, west: 27 };
  const wrap = { north: 1, south: -1, east: -178, west: 178 };

  it.each([
    ['inside', -26, 28, box, true],
    ['on the edges (inclusive)', -25, 27, box, true],
    ['north of the box', -24.9, 28, box, false],
    ['south of the box', -27.1, 28, box, false],
    ['east of the box', -26, 29.1, box, false],
    ['west of the box', -26, 26.9, box, false],
    ['numeric strings', '-26', '28', box, true],
    ['antimeridian, west side', 0, 179, wrap, true],
    ['antimeridian, east side', 0, -179, wrap, true],
    ['antimeridian, exactly 180', 0, 180, wrap, true],
    ['antimeridian, outside (0 lng)', 0, 0, wrap, false],
    ['antimeridian, outside (177)', 0, 177, wrap, false],
    ['null latitude', null, 28, box, false],
    ['empty longitude', -26, '', box, false],
    ['NaN', Number.NaN, 28, box, false],
    ['missing bounds', -26, 28, null, false],
  ])('%s', (_label, lat, lng, bounds, expected) => {
    expect(pointInBounds(lat, lng, bounds)).toBe(expected);
  });
});

describe('sameBounds', () => {
  const a = { north: -25, south: -27, east: 29, west: 27 };

  it('matches identical bounds and differences within epsilon', () => {
    expect(sameBounds(a, { ...a })).toBe(true);
    expect(sameBounds(a, { ...a, north: -25 + 1e-7 })).toBe(true);
  });

  it('rejects differences beyond epsilon on any edge', () => {
    for (const k of ['north', 'south', 'east', 'west']) {
      expect(sameBounds(a, { ...a, [k]: a[k] + 1e-3 })).toBe(false);
    }
    expect(sameBounds(a, { ...a, west: 27.5 }, 1)).toBe(true);
  });

  it('returns false when either side is missing', () => {
    expect(sameBounds(null, a)).toBe(false);
    expect(sameBounds(a, undefined)).toBe(false);
  });
});

describe('boundsSpan', () => {
  it('computes a normal span', () => {
    const b = { north: -25, south: -27, east: 29, west: 27 };
    expect(latSpan(b)).toBe(2);
    expect(lngSpan(b)).toBe(2);
    expect(exceedsMaxSpan(b, 5)).toBe(false);
  });

  it('handles antimeridian crossing (west > east)', () => {
    const b = { north: 1, south: 0, east: -179, west: 179 };
    expect(lngSpan(b)).toBe(2);
    expect(exceedsMaxSpan(b, 5)).toBe(false);
    expect(exceedsMaxSpan({ north: 1, south: 0, east: -170, west: 170 }, 5)).toBe(true);
  });

  it('allows exactly 5 and rejects 5.01 on either axis', () => {
    expect(exceedsMaxSpan({ north: 5, south: 0, east: 5, west: 0 }, 5)).toBe(false);
    expect(exceedsMaxSpan({ north: 5.01, south: 0, east: 5, west: 0 }, 5)).toBe(true);
    expect(exceedsMaxSpan({ north: 5, south: 0, east: 5.01, west: 0 }, 5)).toBe(true);
  });
});
