// Pure helpers that apply one live discovery message to the snapshot items.
// Contract: docs/discovery/realtime-contract.md ("Client rules").
//
// The version map (id -> highest version seen, removals included) is never
// mutated: helpers return a new Map when it changes and the same Map otherwise.
import { pointInBounds } from './boundsSpan';

export const LIVE_UPDATE_TYPES = Object.freeze({ UPSERTED: 'EVENT_UPSERTED', REMOVED: 'EVENT_REMOVED' });

export const LIVE_REASONS = Object.freeze({
  ADDED: 'added',
  UPDATED: 'updated',
  REMOVED: 'removed',
  IGNORED_STALE: 'ignored-stale',
  IGNORED_DUPLICATE: 'ignored-duplicate',
  IGNORED_OUTSIDE: 'ignored-outside',
  IGNORED_FILTERED: 'ignored-filtered',
  IGNORED_LIMIT: 'ignored-limit',
  // REMOVED for an id that is not on the map, with a newer version: nothing to
  // remove, but the version is recorded so a late older upsert can't add it.
  IGNORED_UNKNOWN: 'ignored-unknown',
  IGNORED_INVALID: 'ignored-invalid',
});

const isFiniteNumber = (v) => typeof v === 'number' && Number.isFinite(v);
const isPlainObject = (v) => Boolean(v) && typeof v === 'object' && !Array.isArray(v);

const toMillis = (value) => {
  if (value === null || value === undefined || value === '') return NaN;
  return value instanceof Date ? value.getTime() : Date.parse(value);
};

// Filters in query form, as produced by toQueryFilters: { category?, from?, to? }
// where from/to are ISO instants (local start/end of day). Same rules as the
// backend: exact category, and the event overlaps [from, to] when
// (endTime ?? startTime) >= from and startTime <= to. Status is implicitly
// PUBLISHED because only published events are sent as upserts.
export function matchesFilters(summary, filters = {}) {
  if (!isPlainObject(summary)) return false;
  const { category, from, to } = filters || {};
  if (typeof category === 'string' && category !== '' && summary.category !== category) return false;
  if (!from && !to) return true;
  const start = toMillis(summary.startTime);
  if (Number.isNaN(start)) return false;
  if (from) {
    const endRaw = toMillis(summary.endTime);
    const end = Number.isNaN(endRaw) ? start : endRaw;
    if (end < toMillis(from)) return false;
  }
  if (to && start > toMillis(to)) return false;
  return true;
}

// Highest known version for an id: the version map or the item currently shown.
function knownVersion(versions, id, item) {
  const fromMap = versions && versions.has(id) ? versions.get(id) : undefined;
  const fromItem = item && isFiniteNumber(item.version) ? item.version : undefined;
  if (fromMap === undefined) return fromItem;
  if (fromItem === undefined) return fromMap;
  return Math.max(fromMap, fromItem);
}

function withVersion(versions, id, version) {
  const base = versions instanceof Map ? versions : new Map();
  const current = base.get(id);
  if (current !== undefined && current >= version) return base;
  const next = new Map(base);
  next.set(id, version);
  return next;
}

function isValidUpdate(update) {
  if (!isPlainObject(update)) return false;
  const { type, eventId, version, summary } = update;
  if (type !== LIVE_UPDATE_TYPES.UPSERTED && type !== LIVE_UPDATE_TYPES.REMOVED) return false;
  if (!isFiniteNumber(eventId) || !isFiniteNumber(version)) return false;
  if (type === LIVE_UPDATE_TYPES.UPSERTED) {
    if (!isPlainObject(summary)) return false;
    if (summary.id !== undefined && summary.id !== null && summary.id !== eventId) return false;
  }
  return true;
}

// applyLiveUpdate(items, update, { bounds, filters, versions, limit })
//   -> { items, changed, reason, versions, truncated }
// - items: same array reference when nothing changed (changed === false).
// - versions: the version map after this message (same Map if unchanged).
// - truncated: true only when an add was refused because `limit` was reached.
// bounds are the bounds the shown items were requested for; with no bounds
// nothing is inside, so nothing is added.
export function applyLiveUpdate(items, update, { bounds = null, filters = {}, versions = new Map(), limit = null } = {}) {
  const list = Array.isArray(items) ? items : [];
  const result = (reason, nextItems = list, nextVersions = versions, truncated = false) => ({
    items: nextItems,
    changed: nextItems !== list,
    reason,
    versions: nextVersions,
    truncated,
  });

  if (!isValidUpdate(update)) return result(LIVE_REASONS.IGNORED_INVALID);

  const { type, eventId: id, version, summary } = update;
  const index = list.findIndex((item) => item && item.id === id);
  const known = knownVersion(versions, id, index >= 0 ? list[index] : null);
  const without = () => list.filter((_, i) => i !== index);

  if (type === LIVE_UPDATE_TYPES.REMOVED) {
    // Equal version: REMOVED wins over UPSERTED.
    if (known !== undefined && version < known) return result(LIVE_REASONS.IGNORED_STALE);
    const nextVersions = withVersion(versions, id, version);
    if (index >= 0) return result(LIVE_REASONS.REMOVED, without(), nextVersions);
    const reason = known === version ? LIVE_REASONS.IGNORED_DUPLICATE : LIVE_REASONS.IGNORED_UNKNOWN;
    return result(reason, list, nextVersions);
  }

  // UPSERTED: apply only when strictly newer.
  if (known !== undefined && version < known) return result(LIVE_REASONS.IGNORED_STALE);
  if (known !== undefined && version === known) return result(LIVE_REASONS.IGNORED_DUPLICATE);

  const nextVersions = withVersion(versions, id, version);
  const inside = pointInBounds(summary.latitude, summary.longitude, bounds);
  const matches = inside && matchesFilters(summary, filters);

  if (!matches) {
    // It moved out of the area or no longer matches the filters.
    if (index >= 0) return result(LIVE_REASONS.REMOVED, without(), nextVersions);
    return result(inside ? LIVE_REASONS.IGNORED_FILTERED : LIVE_REASONS.IGNORED_OUTSIDE, list, nextVersions);
  }

  const item = { ...summary, id, version };
  if (index >= 0) {
    const next = list.slice();
    next[index] = item;
    return result(LIVE_REASONS.UPDATED, next, nextVersions);
  }
  if (isFiniteNumber(limit) && list.length >= limit) {
    return result(LIVE_REASONS.IGNORED_LIMIT, list, nextVersions, true);
  }
  return result(LIVE_REASONS.ADDED, [...list, item], nextVersions);
}

// Merges the versions of a snapshot response into the map, keeping the higher
// value per id so the map never goes backwards. Returns the same Map when
// nothing changes.
export function mergeSnapshotVersions(versions, items) {
  const base = versions instanceof Map ? versions : new Map();
  if (!Array.isArray(items)) return base;
  let next = base;
  for (const item of items) {
    if (!item || item.id === undefined || item.id === null || !isFiniteNumber(item.version)) continue;
    const current = next.get(item.id);
    if (current !== undefined && current >= item.version) continue;
    if (next === base) next = new Map(base); // copy once, on the first change
    next.set(item.id, item.version);
  }
  return next;
}
