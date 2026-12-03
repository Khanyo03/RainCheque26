// Pure helpers for the discovery category/date filters.
// Date inputs hold "YYYY-MM-DD" strings, read in the user's LOCAL time zone:
// "from" is the start of that local day, "to" is the end of that local day.

export const EMPTY_FILTERS = Object.freeze({ category: '', fromDate: '', toDate: '' });

const DATE_RE = /^(\d{4})-(\d{2})-(\d{2})$/;
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

// Returns { y, m (0-based), d } or null for empty/invalid input.
export function parseDateInput(value) {
  if (typeof value !== 'string') return null;
  const match = DATE_RE.exec(value.trim());
  if (!match) return null;
  const y = Number(match[1]);
  const m = Number(match[2]) - 1;
  const d = Number(match[3]);
  const check = new Date(y, m, d);
  if (check.getFullYear() !== y || check.getMonth() !== m || check.getDate() !== d) return null;
  return { y, m, d };
}

export function startOfLocalDay(value) {
  const p = parseDateInput(value);
  return p ? new Date(p.y, p.m, p.d, 0, 0, 0, 0) : null;
}

export function endOfLocalDay(value) {
  const p = parseDateInput(value);
  return p ? new Date(p.y, p.m, p.d, 23, 59, 59, 999) : null;
}

// True when both dates are set and "from" is after "to".
export function isInvalidRange({ fromDate, toDate } = {}) {
  const from = startOfLocalDay(fromDate);
  const to = startOfLocalDay(toDate);
  return Boolean(from && to && from > to);
}

export function hasActiveFilters({ category, fromDate, toDate } = {}) {
  return Boolean((category && category.trim()) || fromDate || toDate);
}

// Converts the UI filter value into query params; empty values are omitted.
export function toQueryFilters({ category, fromDate, toDate } = {}) {
  const out = {};
  if (typeof category === 'string' && category.trim() !== '') out.category = category;
  const from = startOfLocalDay(fromDate);
  const to = endOfLocalDay(toDate);
  if (from) out.from = from.toISOString();
  if (to) out.to = to.toISOString();
  return out;
}

const dayMonth = (p) => `${p.d} ${MONTHS[p.m]}`;
const dayMonthYear = (p) => `${dayMonth(p)} ${p.y}`;

// Short human label for a date range, e.g. "20–22 Dec", "30 Dec 2030 – 2 Jan 2031".
export function formatDateRange(fromDate, toDate) {
  const f = parseDateInput(fromDate);
  const t = parseDateInput(toDate);
  if (f && t) {
    if (f.y !== t.y) return `${dayMonthYear(f)} – ${dayMonthYear(t)}`;
    if (f.m === t.m) return f.d === t.d ? dayMonth(f) : `${f.d}–${t.d} ${MONTHS[f.m]}`;
    return `${dayMonth(f)} – ${dayMonth(t)}`;
  }
  if (f) return `From ${dayMonth(f)}`;
  if (t) return `Until ${dayMonth(t)}`;
  return '';
}

// Summary label for the active filters, e.g. "Music · 20–22 Dec". Empty when none.
export function describeFilters({ category, fromDate, toDate } = {}) {
  const parts = [];
  if (category && category.trim()) parts.push(category);
  const range = formatDateRange(fromDate, toDate);
  if (range) parts.push(range);
  return parts.join(' · ');
}
