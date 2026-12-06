import { describe, it, expect } from 'vitest'
import realtimeConfig, { buildRealtimeConfig, deriveRealtimeUrl } from './realtimeConfig'

describe('deriveRealtimeUrl', () => {
  it.each([
    ['http://localhost:8081/api/v1', 'ws://localhost:8081/ws'],
    ['https://api.example.com/api/v1', 'wss://api.example.com/ws'],
    ['https://api.example.com/api/v1/', 'wss://api.example.com/ws'],
    ['https://api.example.com:8443/api/v2', 'wss://api.example.com:8443/ws'],
    ['http://localhost:8081', 'ws://localhost:8081/ws'],
    ['http://localhost:8081/', 'ws://localhost:8081/ws'],
    ['https://example.com/backend/api/v1', 'wss://example.com/backend/ws'],
    ['https://example.com/api', 'wss://example.com/ws'],
    ['http://localhost:8081/api/v1?x=1#h', 'ws://localhost:8081/ws'],
  ])('%s -> %s', (base, expected) => {
    expect(deriveRealtimeUrl(base)).toBe(expected)
  })

  it('resolves a relative base URL against the origin', () => {
    expect(deriveRealtimeUrl('/api/v1', 'https://app.example.com')).toBe('wss://app.example.com/ws')
    expect(deriveRealtimeUrl('/api/v1', 'http://localhost:5173')).toBe('ws://localhost:5173/ws')
  })

  it('returns an empty string for unusable input', () => {
    expect(deriveRealtimeUrl('')).toBe('')
    expect(deriveRealtimeUrl('/api/v1')).toBe('')
    expect(deriveRealtimeUrl('not a url')).toBe('')
    expect(deriveRealtimeUrl('ftp://host/api/v1')).toBe('')
  })
})

describe('buildRealtimeConfig', () => {
  it('is disabled by default and derives the URL from the default API base', () => {
    const c = buildRealtimeConfig({})
    expect(c.enabled).toBe(false)
    expect(c.url).toBe('ws://localhost:8081/ws')
    expect(c.topic).toBe('/topic/discovery/events')
    expect(c.reconnectDelayMs).toBe(5000)
    expect(c.maxReconnectDelayMs).toBe(30000)
    expect(c.heartbeatMs).toBe(10000)
  })

  it('derives the URL from VITE_API_BASE_URL', () => {
    const c = buildRealtimeConfig({ VITE_API_BASE_URL: 'https://api.example.com/api/v1' })
    expect(c.url).toBe('wss://api.example.com/ws')
  })

  it('uses an explicit VITE_REALTIME_URL over the derived one', () => {
    const env = { VITE_API_BASE_URL: 'http://localhost:8081/api/v1' }
    expect(buildRealtimeConfig({ ...env, VITE_REALTIME_URL: ' wss://rt.example.com/socket ' }).url).toBe(
      'wss://rt.example.com/socket'
    )
    expect(buildRealtimeConfig({ ...env, VITE_REALTIME_URL: 'https://rt.example.com/ws' }).url).toBe(
      'wss://rt.example.com/ws'
    )
    expect(buildRealtimeConfig({ ...env, VITE_REALTIME_URL: '/ws' }, 'https://app.example.com').url).toBe(
      'wss://app.example.com/ws'
    )
  })

  it('falls back to the derived URL for a blank or invalid override', () => {
    const env = { VITE_API_BASE_URL: 'http://localhost:8081/api/v1' }
    expect(buildRealtimeConfig({ ...env, VITE_REALTIME_URL: '  ' }).url).toBe('ws://localhost:8081/ws')
    expect(buildRealtimeConfig({ ...env, VITE_REALTIME_URL: 'nope' }).url).toBe('ws://localhost:8081/ws')
  })

  it('enables only for the exact string "true"', () => {
    expect(buildRealtimeConfig({ VITE_REALTIME_ENABLED: 'true' }).enabled).toBe(true)
    expect(buildRealtimeConfig({ VITE_REALTIME_ENABLED: ' true ' }).enabled).toBe(true)
    for (const v of ['TRUE', '1', 'yes', 'false', '']) {
      expect(buildRealtimeConfig({ VITE_REALTIME_ENABLED: v }).enabled).toBe(false)
    }
  })

  it('stays disabled when no URL can be built', () => {
    const c = buildRealtimeConfig({ VITE_REALTIME_ENABLED: 'true', VITE_API_BASE_URL: '/api/v1' })
    expect(c.url).toBe('')
    expect(c.enabled).toBe(false)
  })

  it('returns a frozen config and exposes a default instance', () => {
    expect(Object.isFrozen(buildRealtimeConfig({}))).toBe(true)
    expect(Object.isFrozen(realtimeConfig)).toBe(true)
    // vite.config.js forces realtime off in tests.
    expect(realtimeConfig.enabled).toBe(false)
  })
})
