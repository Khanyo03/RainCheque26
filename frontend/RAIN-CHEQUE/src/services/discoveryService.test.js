import { vi } from 'vitest';
import axios from 'axios';

vi.mock('./api', () => ({ default: { get: vi.fn() } }));

import api from './api';
import {
  searchEventsInBounds,
  searchEventsNearby,
  getDiscoveryEvent,
  toDiscoveryError,
} from './discoveryService';

const bounds = { north: -25, south: -27, east: 29, west: 27 };

describe('discoveryService', () => {
  beforeEach(() => {
    api.get.mockReset();
    api.get.mockResolvedValue({ data: { items: [], count: 0 } });
  });

  it('omits empty values, normalises dates and passes the signal', async () => {
    const signal = new AbortController().signal;
    const from = new Date('2026-12-20T00:00:00Z');
    const result = await searchEventsInBounds(
      { ...bounds, from, to: '2026-12-21T00:00:00.000Z', category: '', limit: undefined },
      { signal }
    );
    expect(result).toEqual({ items: [], count: 0 });
    const [url, config] = api.get.mock.calls[0];
    expect(url).toBe('/discovery/events');
    expect(config.params).toEqual({
      ...bounds,
      from: '2026-12-20T00:00:00.000Z',
      to: '2026-12-21T00:00:00.000Z',
    });
    expect(config.signal).toBe(signal);
  });

  it('keeps a category and limit when provided', async () => {
    await searchEventsInBounds({ ...bounds, category: 'MUSIC', limit: 50 });
    expect(api.get.mock.calls[0][1].params).toMatchObject({ category: 'MUSIC', limit: 50 });
  });

  it('calls the nearby and single-event endpoints', async () => {
    await searchEventsNearby({ latitude: 1, longitude: 2, radiusMeters: 500 });
    expect(api.get.mock.calls[0][0]).toBe('/discovery/events/nearby');
    expect(api.get.mock.calls[0][1].params).toEqual({ latitude: 1, longitude: 2, radiusMeters: 500 });
    await getDiscoveryEvent(7);
    expect(api.get.mock.calls[1][0]).toBe('/discovery/events/7');
  });

  it('nearby search drops empty filters, normalises dates and passes the signal', async () => {
    const signal = new AbortController().signal;
    await searchEventsNearby(
      { latitude: -26.2, longitude: 28, radiusMeters: 5000, from: new Date('2026-12-20T00:00:00Z'), category: ' ', limit: 25 },
      { signal }
    );
    const [url, config] = api.get.mock.calls[0];
    expect(url).toBe('/discovery/events/nearby');
    expect(config.params).toEqual({
      latitude: -26.2,
      longitude: 28,
      radiusMeters: 5000,
      from: '2026-12-20T00:00:00.000Z',
      limit: 25,
    });
    expect(config.signal).toBe(signal);
  });

  it('getDiscoveryEvent encodes the id, returns data and surfaces a 404 that maps to notFound', async () => {
    api.get.mockResolvedValueOnce({ data: { id: 'a/b' } });
    await expect(getDiscoveryEvent('a/b')).resolves.toEqual({ id: 'a/b' });
    expect(api.get.mock.calls[0][0]).toBe('/discovery/events/a%2Fb');

    const notFound = { response: { status: 404, data: { message: 'Event not found' } } };
    api.get.mockRejectedValueOnce(notFound);
    const caught = await getDiscoveryEvent(99).catch((e) => e);
    expect(toDiscoveryError(caught)).toMatchObject({ kind: 'notFound', message: 'Event not found' });
  });

  describe('toDiscoveryError', () => {
    it('maps 400 with fieldErrors', () => {
      const fieldErrors = [{ field: 'north', message: 'bad' }];
      const e = toDiscoveryError({ response: { status: 400, data: { message: 'Invalid', fieldErrors } } });
      expect(e).toEqual({ kind: 'validation', message: 'Invalid', fieldErrors });
    });
    it('maps 404', () => {
      expect(toDiscoveryError({ response: { status: 404, data: { message: 'Event not found' } } }).kind).toBe('notFound');
    });
    it('maps no response to network', () => {
      expect(toDiscoveryError(new Error('Network Error')).kind).toBe('network');
    });
    it('maps 500 to server', () => {
      const e = toDiscoveryError({ response: { status: 500, data: {} } });
      expect(e.kind).toBe('server');
      expect(e.fieldErrors).toEqual([]);
    });
    it('maps cancellation to aborted', () => {
      expect(toDiscoveryError(new axios.CanceledError('canceled')).kind).toBe('aborted');
      expect(toDiscoveryError({ name: 'CanceledError' }).kind).toBe('aborted');
    });
  });
});
