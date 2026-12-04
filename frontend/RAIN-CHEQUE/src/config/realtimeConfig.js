// Real-time discovery (STOMP over WebSocket) configuration.
// Values come from Vite env vars (VITE_*), which are inlined into the public
// bundle. Never put server-side secrets here.
// Backend contract: docs/discovery/realtime-contract.md

export const DEFAULT_API_BASE_URL = 'http://localhost:8081/api/v1' // same fallback as services/api.js
export const REALTIME_PATH = '/ws'
export const DISCOVERY_TOPIC = '/topic/discovery/events'
// First reconnect delay; later attempts back off exponentially up to the cap.
export const DEFAULT_RECONNECT_DELAY_MS = 5000
export const DEFAULT_MAX_RECONNECT_DELAY_MS = 30000
// Matches the backend raincheque.realtime.heartbeat-ms default.
export const DEFAULT_HEARTBEAT_MS = 10000

const WS_PROTOCOLS = { 'http:': 'ws:', 'https:': 'wss:', 'ws:': 'ws:', 'wss:': 'wss:' }

// Parses `value` (absolute, or relative to `origin`) and switches http(s) to
// ws(s). Returns null for blanks, unparseable values and other schemes.
const toWsUrl = (value, origin) => {
  const text = String(value ?? '').trim()
  if (!text) return null
  let url
  try {
    url = origin ? new URL(text, origin) : new URL(text)
  } catch {
    return null
  }
  const protocol = WS_PROTOCOLS[url.protocol]
  if (!protocol) return null
  url.protocol = protocol
  url.search = ''
  url.hash = ''
  return url
}

// Derives the socket URL from the REST base URL:
//   http://localhost:8081/api/v1      -> ws://localhost:8081/ws
//   https://api.example.com/api/v1/   -> wss://api.example.com/ws
//   https://example.com/backend/api   -> wss://example.com/backend/ws
//   /api/v1 (with origin https://app) -> wss://app/ws
// A trailing /api or /api/vN segment is dropped; any prefix before it is kept.
// Returns '' when the base URL cannot be parsed.
export function deriveRealtimeUrl(apiBaseUrl, origin) {
  const url = toWsUrl(apiBaseUrl, origin)
  if (!url) return ''
  const prefix = url.pathname.replace(/\/+$/, '').replace(/\/api(\/v\d+)?$/i, '')
  url.pathname = `${prefix}${REALTIME_PATH}`
  return url.toString()
}

// Explicit VITE_REALTIME_URL wins (http(s) is accepted and converted to ws(s));
// an invalid or blank value falls back to the derived URL.
export function resolveRealtimeUrl(env = {}, origin) {
  const explicit = toWsUrl(env.VITE_REALTIME_URL, origin)
  if (explicit) return explicit.toString()
  const base = String(env.VITE_API_BASE_URL ?? '').trim() || DEFAULT_API_BASE_URL
  return deriveRealtimeUrl(base, origin)
}

// `origin` resolves relative URLs (e.g. VITE_API_BASE_URL=/api/v1 behind a proxy).
export function buildRealtimeConfig(env = {}, origin) {
  const url = resolveRealtimeUrl(env, origin)
  return Object.freeze({
    // Off unless exactly "true", and only when a usable URL exists.
    enabled: String(env.VITE_REALTIME_ENABLED ?? '').trim() === 'true' && url !== '',
    url,
    topic: DISCOVERY_TOPIC,
    reconnectDelayMs: DEFAULT_RECONNECT_DELAY_MS,
    maxReconnectDelayMs: DEFAULT_MAX_RECONNECT_DELAY_MS,
    heartbeatMs: DEFAULT_HEARTBEAT_MS,
  })
}

const browserOrigin = typeof window !== 'undefined' && window.location ? window.location.origin : undefined

const realtimeConfig = buildRealtimeConfig(import.meta.env, browserOrigin)

export default realtimeConfig
