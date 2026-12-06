// Pure helpers for the discovery bounds span limit. Mirrors the backend:
// longitude span is antimeridian-aware (west > east means the box wraps).

export const latSpan = ({ north, south }) => north - south

export const lngSpan = ({ east, west }) => (east >= west ? east - west : (180 - west) + (east + 180))

// True when two bounds objects match on all four edges within eps degrees.
export function sameBounds(a, b, eps = 1e-6) {
  if (!a || !b) return false
  return ['north', 'south', 'east', 'west'].every((k) => Math.abs(a[k] - b[k]) <= eps)
}

// True when the point lies inside the bounds (edges inclusive). Longitude is
// antimeridian-aware: west > east means the box wraps through 180/-180.
// Non-numeric coordinates or missing bounds return false.
export function pointInBounds(lat, lng, bounds) {
  if (!bounds || lat === null || lat === undefined || lat === '' || lng === null || lng === undefined || lng === '') {
    return false
  }
  const y = Number(lat)
  const x = Number(lng)
  if (!Number.isFinite(y) || !Number.isFinite(x)) return false
  const { north, south, east, west } = bounds
  if (y < south || y > north) return false
  return west <= east ? x >= west && x <= east : x >= west || x <= east
}

// True when either axis exceeds maxDegrees (exactly maxDegrees is allowed).
// A small epsilon absorbs floating point noise from map bounds arithmetic.
export function exceedsMaxSpan(bounds, maxDegrees = 5) {
  const eps = 1e-9
  return latSpan(bounds) > maxDegrees + eps || lngSpan(bounds) > maxDegrees + eps
}
