// Cached copy of the signed-in user in localStorage (privacy review F-4).
// Keep only what the UI reads: Navbar/Dashboard (fullName, email), AdminRoute/Navbar (role),
// EventDetailPage checkout (email), plus id. Phone numbers and anything else are never cached.

export const USER_CACHE_KEY = 'user';
export const CACHED_USER_FIELDS = ['id', 'email', 'fullName', 'role'];

export function sanitizeUser(user) {
  if (!user || typeof user !== 'object') return null;
  const clean = {};
  for (const field of CACHED_USER_FIELDS) {
    if (user[field] !== undefined && user[field] !== null) clean[field] = user[field];
  }
  return clean;
}

export function writeCachedUser(user) {
  const clean = sanitizeUser(user);
  if (clean) localStorage.setItem(USER_CACHE_KEY, JSON.stringify(clean));
  return clean;
}

/**
 * Strip non-allowed fields (e.g. phone, phoneNumber) from an existing cache entry.
 * Returns the sanitized user, or null when there is no valid cached user. Invalid JSON is left
 * as-is so existing pages keep their redirect-to-login handling.
 */
export function migrateUserCache() {
  const raw = localStorage.getItem(USER_CACHE_KEY);
  if (!raw || raw.trim() === '') return null;
  let parsed;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!parsed || typeof parsed !== 'object') return null;
  const clean = sanitizeUser(parsed);
  if (Object.keys(parsed).some((k) => !CACHED_USER_FIELDS.includes(k))) {
    localStorage.setItem(USER_CACHE_KEY, JSON.stringify(clean));
  }
  return clean;
}
