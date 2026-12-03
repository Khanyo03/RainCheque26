import { describe, it, expect } from 'vitest'
import mapsConfig, { buildMapsConfig } from './mapsConfig'

describe('buildMapsConfig', () => {
  it('uses defaults with an empty env', () => {
    const c = buildMapsConfig({})
    expect(c.apiKey).toBe('')
    expect(c.isMapsConfigured).toBe(false)
    expect(c.mapId).toBe('DEMO_MAP_ID')
    expect(c.defaultCenter).toEqual({ lat: -26.2041, lng: 28.0473 })
    expect(c.defaultZoom).toBe(11)
    expect(c.placesEnabled).toBe(false)
  })

  it('applies valid overrides', () => {
    const c = buildMapsConfig({
      VITE_GOOGLE_MAPS_API_KEY: ' abc ',
      VITE_GOOGLE_MAPS_MAP_ID: 'my-map',
      VITE_MAP_DEFAULT_LAT: '-33.9249',
      VITE_MAP_DEFAULT_LNG: '18.4241',
      VITE_MAP_DEFAULT_ZOOM: '8',
      VITE_PLACES_ENABLED: 'true',
    })
    expect(c.apiKey).toBe('abc')
    expect(c.isMapsConfigured).toBe(true)
    expect(c.mapId).toBe('my-map')
    expect(c.defaultCenter).toEqual({ lat: -33.9249, lng: 18.4241 })
    expect(c.defaultZoom).toBe(8)
    expect(c.placesEnabled).toBe(true)
  })

  it('falls back for invalid or out-of-range lat/lng/zoom', () => {
    const c = buildMapsConfig({
      VITE_MAP_DEFAULT_LAT: '95',
      VITE_MAP_DEFAULT_LNG: 'abc',
      VITE_MAP_DEFAULT_ZOOM: 'x',
    })
    expect(c.defaultCenter).toEqual({ lat: -26.2041, lng: 28.0473 })
    expect(c.defaultZoom).toBe(11)
    expect(buildMapsConfig({ VITE_MAP_DEFAULT_LNG: '-181' }).defaultCenter.lng).toBe(28.0473)
  })

  it('clamps zoom to 1-20', () => {
    expect(buildMapsConfig({ VITE_MAP_DEFAULT_ZOOM: '0' }).defaultZoom).toBe(1)
    expect(buildMapsConfig({ VITE_MAP_DEFAULT_ZOOM: '99' }).defaultZoom).toBe(20)
  })

  it('treats empty or whitespace key as not configured', () => {
    expect(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: '' }).isMapsConfigured).toBe(false)
    expect(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: '   ' }).isMapsConfigured).toBe(false)
  })

  it('enables places only for the exact string "true"', () => {
    expect(buildMapsConfig({ VITE_PLACES_ENABLED: 'true' }).placesEnabled).toBe(true)
    for (const v of ['TRUE', '1', 'yes', 'false', '']) {
      expect(buildMapsConfig({ VITE_PLACES_ENABLED: v }).placesEnabled).toBe(false)
    }
  })

  it('parses boundsDebounceMs with default 400 and clamp 0-2000', () => {
    expect(buildMapsConfig({}).boundsDebounceMs).toBe(400)
    expect(buildMapsConfig({ VITE_MAP_BOUNDS_DEBOUNCE_MS: '250' }).boundsDebounceMs).toBe(250)
    expect(buildMapsConfig({ VITE_MAP_BOUNDS_DEBOUNCE_MS: '0' }).boundsDebounceMs).toBe(0)
    expect(buildMapsConfig({ VITE_MAP_BOUNDS_DEBOUNCE_MS: '-5' }).boundsDebounceMs).toBe(0)
    expect(buildMapsConfig({ VITE_MAP_BOUNDS_DEBOUNCE_MS: '99999' }).boundsDebounceMs).toBe(2000)
    expect(buildMapsConfig({ VITE_MAP_BOUNDS_DEBOUNCE_MS: 'abc' }).boundsDebounceMs).toBe(400)
    expect(buildMapsConfig({ VITE_MAP_BOUNDS_DEBOUNCE_MS: '  ' }).boundsDebounceMs).toBe(400)
  })

  it('returns a frozen config and exposes a default instance', () => {
    expect(Object.isFrozen(buildMapsConfig({}))).toBe(true)
    expect(Object.isFrozen(mapsConfig)).toBe(true)
  })
})
