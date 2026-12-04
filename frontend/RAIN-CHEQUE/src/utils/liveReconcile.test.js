import { LIVE_REASONS as R, applyLiveUpdate, matchesFilters, mergeSnapshotVersions } from './liveReconcile';
import { toQueryFilters } from './discoveryFilters';

const BOUNDS = { north: -25, south: -27, east: 29, west: 27 };
const INSIDE = { latitude: -26, longitude: 28 };
const OUTSIDE = { latitude: -33.9, longitude: 18.4 };

const summary = (id, version, extra = {}) => ({
  id,
  version,
  title: `Event ${id} v${version}`,
  category: 'Music',
  startTime: '2030-05-15T12:00:00Z',
  endTime: '2030-05-15T15:00:00Z',
  ...INSIDE,
  distanceMeters: null,
  minPrice: 100,
  detailsPath: `/events/${id}`,
  ...extra,
});
const up = (id, version, extra) => ({ type: 'EVENT_UPSERTED', eventId: id, version, occurredAt: null, summary: summary(id, version, extra) });
const rm = (id, version) => ({ type: 'EVENT_REMOVED', eventId: id, version, occurredAt: null, summary: null });

const versionsOf = (items) => mergeSnapshotVersions(new Map(), items);

describe('applyLiveUpdate', () => {
  const a1 = summary(1, 1);
  const b2 = summary(2, 2);
  const base = [a1, b2];

  // [label, items, update, ctx overrides, expected reason, expected ids (null = same reference)]
  it.each([
    ['adds an unknown event inside the bounds', base, up(3, 1), {}, R.ADDED, [1, 2, 3]],
    ['ignores an unknown event outside the bounds', base, up(3, 1, OUTSIDE), {}, R.IGNORED_OUTSIDE, null],
    ['removes a shown event that moved outside', base, up(1, 2, OUTSIDE), {}, R.REMOVED, [2]],
    ['ignores an unknown event that fails the filters', base, up(3, 1, { category: 'Sport' }), { filters: { category: 'Music' } }, R.IGNORED_FILTERED, null],
    ['removes a shown event that no longer matches the filters', base, up(1, 2, { category: 'Sport' }), { filters: { category: 'Music' } }, R.REMOVED, [2]],
    ['updates a shown event in place', base, up(1, 2), {}, R.UPDATED, [1, 2]],
    ['ignores a stale upsert', base, up(2, 1), {}, R.IGNORED_STALE, null],
    ['ignores a duplicate upsert', base, up(2, 2), {}, R.IGNORED_DUPLICATE, null],
    ['removes at an equal version (REMOVED wins)', base, rm(2, 2), {}, R.REMOVED, [1]],
    ['removes at a newer version', base, rm(1, 5), {}, R.REMOVED, [2]],
    ['ignores a stale removal', base, rm(2, 1), {}, R.IGNORED_STALE, null],
    ['records an unknown removal without changing items', base, rm(9, 4), {}, R.IGNORED_UNKNOWN, null],
    ['refuses an add over the limit', base, up(3, 1), { limit: 2 }, R.IGNORED_LIMIT, null],
    ['still updates in place at the limit', base, up(1, 2), { limit: 2 }, R.UPDATED, [1, 2]],
    ['ignores everything when bounds are missing', base, up(3, 1), { bounds: null }, R.IGNORED_OUTSIDE, null],
    ['adds inside antimeridian bounds', [], up(3, 1, { latitude: 0, longitude: -179.5 }), { bounds: { north: 1, south: -1, east: -178, west: 178 } }, R.ADDED, [3]],
    ['ignores outside antimeridian bounds', [], up(3, 1, { latitude: 0, longitude: 170 }), { bounds: { north: 1, south: -1, east: -178, west: 178 } }, R.IGNORED_OUTSIDE, null],
  ])('%s', (_label, items, update, ctx, reason, ids) => {
    const res = applyLiveUpdate(items, update, { bounds: BOUNDS, filters: {}, versions: versionsOf(items), limit: null, ...ctx });
    expect(res.reason).toBe(reason);
    if (ids === null) {
      expect(res.items).toBe(items);
      expect(res.changed).toBe(false);
    } else {
      expect(res.items.map((i) => i.id)).toEqual(ids);
      expect(res.changed).toBe(true);
    }
  });

  it('replaces the item data and keeps its position', () => {
    const res = applyLiveUpdate(base, up(1, 3, { title: 'Renamed' }), { bounds: BOUNDS, versions: versionsOf(base) });
    expect(res.items[0]).toMatchObject({ id: 1, version: 3, title: 'Renamed' });
    expect(res.items[1]).toBe(b2);
    expect(res.versions.get(1)).toBe(3);
  });

  it('does not resurrect a removed event with a late upsert of an older or equal version', () => {
    let versions = versionsOf(base);
    let items = base;
    ({ items, versions } = applyLiveUpdate(items, rm(1, 4), { bounds: BOUNDS, versions }));
    expect(items.map((i) => i.id)).toEqual([2]);
    for (const late of [up(1, 3), up(1, 4)]) {
      const res = applyLiveUpdate(items, late, { bounds: BOUNDS, versions });
      expect(res.items).toBe(items);
      expect([R.IGNORED_STALE, R.IGNORED_DUPLICATE]).toContain(res.reason);
    }
    expect(applyLiveUpdate(items, up(1, 5), { bounds: BOUNDS, versions }).reason).toBe(R.ADDED);
  });

  it('records the version of an unknown removal so an older upsert is ignored', () => {
    const { versions } = applyLiveUpdate([], rm(7, 3), { bounds: BOUNDS, versions: new Map() });
    expect(versions.get(7)).toBe(3);
    expect(applyLiveUpdate([], up(7, 2), { bounds: BOUNDS, versions }).reason).toBe(R.IGNORED_STALE);
    expect(applyLiveUpdate([], rm(7, 3), { bounds: BOUNDS, versions }).reason).toBe(R.IGNORED_DUPLICATE);
  });

  it('records the version of an ignored outside upsert', () => {
    const { versions } = applyLiveUpdate([], up(7, 3, OUTSIDE), { bounds: BOUNDS, versions: new Map() });
    expect(versions.get(7)).toBe(3);
    expect(applyLiveUpdate([], up(7, 2), { bounds: BOUNDS, versions }).reason).toBe(R.IGNORED_STALE);
  });

  it('uses the item version when the version map has no entry', () => {
    const res = applyLiveUpdate(base, up(2, 2), { bounds: BOUNDS, versions: new Map() });
    expect(res.reason).toBe(R.IGNORED_DUPLICATE);
  });

  it('marks the view truncated when the limit refuses an add', () => {
    const res = applyLiveUpdate(base, up(3, 1), { bounds: BOUNDS, versions: versionsOf(base), limit: 2 });
    expect(res.truncated).toBe(true);
    expect(applyLiveUpdate(base, up(3, 1), { bounds: BOUNDS, versions: versionsOf(base), limit: 3 }).truncated).toBe(false);
  });

  it('returns the same versions Map when nothing is recorded', () => {
    const versions = versionsOf(base);
    expect(applyLiveUpdate(base, up(2, 1), { bounds: BOUNDS, versions }).versions).toBe(versions);
    expect(applyLiveUpdate(base, { type: 'nope' }, { bounds: BOUNDS, versions }).versions).toBe(versions);
  });

  it.each([
    ['null', null],
    ['unknown type', { type: 'EVENT_DELETED', eventId: 1, version: 2, summary: null }],
    ['missing id', { type: 'EVENT_REMOVED', version: 2, summary: null }],
    ['string version', { type: 'EVENT_REMOVED', eventId: 1, version: '2', summary: null }],
    ['upsert without summary', { type: 'EVENT_UPSERTED', eventId: 1, version: 2, summary: null }],
    ['summary id mismatch', { ...up(1, 2), summary: summary(5, 2) }],
  ])('ignores an invalid message (%s)', (_label, update) => {
    const res = applyLiveUpdate(base, update, { bounds: BOUNDS, versions: versionsOf(base) });
    expect(res).toMatchObject({ reason: R.IGNORED_INVALID, changed: false });
    expect(res.items).toBe(base);
  });
});

describe('matchesFilters', () => {
  const query = toQueryFilters({ category: '', fromDate: '2030-05-10', toDate: '2030-05-20' });

  it.each([
    ['inside the range', { startTime: '2030-05-15T12:00:00Z', endTime: '2030-05-15T15:00:00Z' }, true],
    ['started before, ends inside (overlap)', { startTime: '2030-05-05T12:00:00Z', endTime: '2030-05-12T12:00:00Z' }, true],
    ['ended before the range', { startTime: '2030-05-01T12:00:00Z', endTime: '2030-05-02T12:00:00Z' }, false],
    ['starts after the range', { startTime: '2030-05-25T12:00:00Z', endTime: null }, false],
    ['no end time uses the start', { startTime: '2030-05-15T12:00:00Z', endTime: null }, true],
    ['no start time', { startTime: null, endTime: null }, false],
  ])('date overlap: %s', (_label, times, expected) => {
    expect(matchesFilters(summary(1, 1, times), query)).toBe(expected);
  });

  it('matches the category exactly and passes with no filters', () => {
    expect(matchesFilters(summary(1, 1), { category: 'Music' })).toBe(true);
    expect(matchesFilters(summary(1, 1), { category: 'music' })).toBe(false);
    expect(matchesFilters(summary(1, 1), {})).toBe(true);
  });
});

describe('mergeSnapshotVersions', () => {
  it('keeps the higher version per id and returns the same Map when unchanged', () => {
    const start = new Map([[1, 5]]);
    const merged = mergeSnapshotVersions(start, [{ id: 1, version: 3 }, { id: 2, version: 2 }]);
    expect(merged).not.toBe(start);
    expect([...merged]).toEqual([[1, 5], [2, 2]]);
    expect(start.has(2)).toBe(false);
    expect(mergeSnapshotVersions(merged, [{ id: 1, version: 4 }, { id: 3 }])).toBe(merged);
  });
});

// Order independence: any delivery order of the same messages ends in the same
// state as delivering them sorted by version per id (REMOVED after UPSERTED at
// an equal version). Seeded PRNG so failures are reproducible; no limit,
// because a full view makes the result depend on which add came first.
describe('applyLiveUpdate order independence (randomized, fixed seed)', () => {
  const mulberry32 = (seed) => () => {
    let t = (seed += 0x6d2b79f5);
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };

  const SEED = 20260501;
  const TRIALS = 300;
  const filters = { category: 'Music' };

  const run = (initial, messages) => {
    let items = initial;
    let versions = versionsOf(initial);
    for (const m of messages) ({ items, versions } = applyLiveUpdate(items, m, { bounds: BOUNDS, filters, versions }));
    return { items: [...items].sort((x, y) => x.id - y.id), versions: [...versions].sort((x, y) => x[0] - y[0]) };
  };

  it(`holds for ${TRIALS} random sequences`, () => {
    const rand = mulberry32(SEED);
    const pick = (arr) => arr[Math.floor(rand() * arr.length)];

    for (let trial = 0; trial < TRIALS; trial += 1) {
      const ids = [1, 2, 3, 4];
      const initial = ids.filter(() => rand() < 0.5).map((id) => summary(id, 1));
      const messages = [];
      for (const id of ids) {
        for (let v = 0; v <= 5; v += 1) {
          const kind = rand();
          if (kind < 0.35) continue;
          // One summary per (id, version): real duplicates carry the same data.
          const where = pick([INSIDE, INSIDE, OUTSIDE]);
          const category = pick(['Music', 'Music', 'Sport']);
          const upsert = up(id, v, { ...where, category });
          const removed = rm(id, v);
          if (kind < 0.65) messages.push(upsert);
          else if (kind < 0.85) messages.push(removed);
          else messages.push(upsert, removed);
          if (rand() < 0.3) messages.push(messages[messages.length - 1]); // duplicate delivery
        }
      }

      const shuffled = [...messages];
      for (let i = shuffled.length - 1; i > 0; i -= 1) {
        const j = Math.floor(rand() * (i + 1));
        [shuffled[i], shuffled[j]] = [shuffled[j], shuffled[i]];
      }
      const sorted = [...messages].sort(
        (x, y) => x.eventId - y.eventId || x.version - y.version || (x.type === 'EVENT_REMOVED') - (y.type === 'EVENT_REMOVED')
      );

      const expected = run(initial, sorted);
      const actual = run(initial, shuffled);
      expect(actual, `seed ${SEED}, trial ${trial}`).toEqual(expected);

      // Independent oracle: each id ends in the state set by its winning message.
      for (const id of ids) {
        const own = sorted.filter((m) => m.eventId === id);
        const start = initial.find((i) => i.id === id);
        const winner = own.at(-1);
        const wins = winner && (!start || winner.version > 1 || (winner.version === 1 && winner.type === 'EVENT_REMOVED'));
        let present;
        if (!wins) present = Boolean(start);
        else if (winner.type === 'EVENT_REMOVED') present = false;
        else present = winner.summary.latitude === INSIDE.latitude && winner.summary.category === 'Music';
        expect(actual.items.some((i) => i.id === id), `seed ${SEED}, trial ${trial}, id ${id}`).toBe(present);
      }
    }
  });
});
