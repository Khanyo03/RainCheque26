// Google Maps / discovery configuration.
// All values come from Vite env vars (VITE_*), which are inlined into the
// public bundle. Never put server-side secrets here.

export const DEFAULT_LAT = -26.2041 // Johannesburg
export const DEFAULT_LNG = 28.0473
export const DEFAULT_ZOOM = 11
export const MIN_ZOOM = 1
export const MAX_ZOOM = 20
// Google's built-in demo Map ID. Fine for development; create a real Map ID
// in Google Cloud Console for production.
export const DEMO_MAP_ID = 'DEMO_MAP_ID'
// Keep in sync with the backend discovery bounds limit (degrees per axis).
export const DEFAULT_MAX_BOUNDS_SPAN = 5

// Quiet time after the last map movement before a new snapshot is requested.
export const DEFAULT_BOUNDS_DEBOUNCE_MS = 400
export const MAX_BOUNDS_DEBOUNCE_MS = 2000

const parseNumber = (value, fallback, min, max) => {
  if (value === undefined || value === null || String(value).trim() === '') return fallback
  const n = Number(value)
  if (!Number.isFinite(n) || n < min || n > max) return fallback
  return n
}

export function buildMapsConfig(env = {}) {
  const apiKey = String(env.VITE_GOOGLE_MAPS_API_KEY ?? '').trim()
  const mapId = String(env.VITE_GOOGLE_MAPS_MAP_ID ?? '').trim() || DEMO_MAP_ID
  const zoom = parseNumber(env.VITE_MAP_DEFAULT_ZOOM, DEFAULT_ZOOM, -Infinity, Infinity)
  return Object.freeze({
    apiKey,
    isMapsConfigured: apiKey.length > 0,
    mapId,
    defaultCenter: Object.freeze({
      lat: parseNumber(env.VITE_MAP_DEFAULT_LAT, DEFAULT_LAT, -90, 90),
      lng: parseNumber(env.VITE_MAP_DEFAULT_LNG, DEFAULT_LNG, -180, 180),
    }),
    defaultZoom: Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, zoom)),
    maxBoundsSpanDegrees: parseNumber(env.VITE_MAP_MAX_BOUNDS_SPAN, DEFAULT_MAX_BOUNDS_SPAN, 0.000001, 360),
    // Invalid/blank -> 400; numeric values are clamped to 0-2000.
    boundsDebounceMs: Math.min(
      MAX_BOUNDS_DEBOUNCE_MS,
      Math.max(0, parseNumber(env.VITE_MAP_BOUNDS_DEBOUNCE_MS, DEFAULT_BOUNDS_DEBOUNCE_MS, -Infinity, Infinity))
    ),
    placesEnabled: String(env.VITE_PLACES_ENABLED ?? '').trim() === 'true',
  })
}

const mapsConfig = buildMapsConfig(import.meta.env)

export const { apiKey, isMapsConfigured, mapId, defaultCenter, defaultZoom, placesEnabled, maxBoundsSpanDegrees } = mapsConfig
export default mapsConfig
