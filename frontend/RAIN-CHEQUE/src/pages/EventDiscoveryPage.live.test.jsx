import { act, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

const rt = vi.hoisted(() => ({ created: [] }));

vi.mock('../services/realtimeClient', async () => {
  const actual = await vi.importActual('../services/realtimeClient');
  return {
    ...actual,
    createRealtimeClient: vi.fn((options) => {
      const client = { options, start: vi.fn(), stop: vi.fn() };
      rt.created.push(client);
      return client;
    }),
  };
});

vi.mock('@vis.gl/react-google-maps', () => ({
  APIProvider: ({ children }) => <div>{children}</div>,
  Map: ({ children }) => <div data-testid="map">{children}</div>,
  useApiLoadingStatus: () => 'LOADED',
  useMap: () => null,
  AdvancedMarker: () => null,
  Pin: () => null,
}));

vi.mock('../services/discoveryService', async () => {
  const actual = await vi.importActual('../services/discoveryService');
  return { ...actual, searchEventsInBounds: vi.fn() };
});

vi.mock('../services/api', async () => {
  const actual = await vi.importActual('../services/api');
  return { ...actual, eventService: { ...actual.eventService, getCategories: vi.fn(() => Promise.resolve({ data: [] })) } };
});

import { createRealtimeClient } from '../services/realtimeClient';
import EventDiscoveryPage from './EventDiscoveryPage';

const MAPS = { isMapsConfigured: true, apiKey: 'k', maxBoundsSpanDegrees: 5, boundsDebounceMs: 0 };
const LIVE = { enabled: true, url: 'ws://localhost:8081/ws', reconnectDelayMs: 5000, maxReconnectDelayMs: 30000, heartbeatMs: 10000 };

const renderPage = ({ mapsConfig = MAPS, realtimeConfig = LIVE } = {}) =>
  render(
    <MemoryRouter>
      <EventDiscoveryPage mapsConfig={mapsConfig} realtimeConfig={realtimeConfig} />
    </MemoryRouter>
  );

const emitStatus = (s) => act(() => rt.created.at(-1).options.onStatusChange(s));

describe('EventDiscoveryPage live status', () => {
  beforeEach(() => {
    rt.created.length = 0;
    createRealtimeClient.mockClear();
  });

  it('shows nothing and creates no client when realtime is disabled', () => {
    renderPage({ realtimeConfig: { ...LIVE, enabled: false } });
    expect(createRealtimeClient).not.toHaveBeenCalled();
    expect(screen.queryByTestId('discovery-live-status')).not.toBeInTheDocument();
  });

  it('does not connect when the map is not configured', () => {
    renderPage({ mapsConfig: { isMapsConfigured: false } });
    expect(createRealtimeClient).not.toHaveBeenCalled();
    expect(screen.queryByTestId('discovery-live-status')).not.toBeInTheDocument();
  });

  it('connects with the configured URL and shows nothing while connecting', () => {
    renderPage();
    expect(rt.created).toHaveLength(1);
    expect(rt.created[0].options).toMatchObject({ url: LIVE.url, reconnectDelayMs: 5000, heartbeatMs: 10000 });
    expect(rt.created[0].start).toHaveBeenCalledTimes(1);
    expect(screen.queryByTestId('discovery-live-status')).not.toBeInTheDocument();
  });

  it('shows "Live" when connected and "Live updates paused" when disconnected or in error', () => {
    renderPage();
    emitStatus('connected');
    expect(screen.getByTestId('discovery-live-status')).toHaveTextContent(/^Live$/);

    emitStatus('disconnected');
    expect(screen.getByTestId('discovery-live-status')).toHaveTextContent('Live updates paused');

    emitStatus('connected');
    emitStatus('error');
    expect(screen.getByTestId('discovery-live-status')).toHaveTextContent('Live updates paused');
    // The map keeps rendering whatever the socket status is.
    expect(screen.getByTestId('map')).toBeInTheDocument();
  });

  it('accepts updates without breaking the page and stops the client on unmount', () => {
    const { unmount } = renderPage();
    emitStatus('connected');
    act(() => {
      rt.created[0].options.onUpdate({ type: 'EVENT_REMOVED', eventId: 1, version: 2, occurredAt: null, summary: null });
    });
    expect(screen.getByTestId('map')).toBeInTheDocument();
    unmount();
    expect(rt.created[0].stop).toHaveBeenCalledTimes(1);
  });
});
