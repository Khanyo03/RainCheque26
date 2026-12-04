import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

// Live updates applied to the map: AC 7 (publish appears), AC 8 (update
// changes), AC 9 (cancel removes), FR-8 (stale ignored).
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

// Bounds north -25, south -27, east 29, west 27 on the first idle.
vi.mock('@vis.gl/react-google-maps', async () => {
  const React = await import('react');
  const bounds = {
    getNorthEast: () => ({ lat: () => -25, lng: () => 29 }),
    getSouthWest: () => ({ lat: () => -27, lng: () => 27 }),
  };
  return {
    APIProvider: ({ children }) => <div>{children}</div>,
    Map: ({ children, onIdle }) => {
      React.useEffect(() => {
        onIdle({ map: { getBounds: () => bounds } });
        // eslint-disable-next-line react-hooks/exhaustive-deps
      }, []);
      return <div data-testid="map">{children}</div>;
    },
    useApiLoadingStatus: () => 'LOADED',
    useMap: () => null,
    AdvancedMarker: React.forwardRef(({ title, onClick }, ref) => (
      <button ref={ref} onClick={onClick}>{`marker-${title}`}</button>
    )),
    Pin: () => null,
  };
});

vi.mock('../services/discoveryService', async () => {
  const actual = await vi.importActual('../services/discoveryService');
  return { ...actual, searchEventsInBounds: vi.fn() };
});

vi.mock('../services/api', async () => {
  const actual = await vi.importActual('../services/api');
  return { ...actual, eventService: { ...actual.eventService, getCategories: vi.fn(() => Promise.resolve({ data: [] })) } };
});

import { searchEventsInBounds } from '../services/discoveryService';
import EventDiscoveryPage from './EventDiscoveryPage';

const MAPS = { isMapsConfigured: true, apiKey: 'k', maxBoundsSpanDegrees: 5, boundsDebounceMs: 0 };
const LIVE = { enabled: true, url: 'ws://localhost:8081/ws', reconnectDelayMs: 5000, maxReconnectDelayMs: 30000, heartbeatMs: 10000 };

const ev = (id, title, version = 1, extra = {}) => ({
  id,
  version,
  title,
  category: 'Music',
  venueName: `Venue ${id}`,
  startTime: '2030-05-01T18:30:00Z',
  endTime: null,
  latitude: -26,
  longitude: 28,
  distanceMeters: null,
  minPrice: 100,
  detailsPath: `/events/${id}`,
  ...extra,
});

const upsert = (summary) => ({ type: 'EVENT_UPSERTED', eventId: summary.id, version: summary.version, occurredAt: null, summary });
const removed = (id, version) => ({ type: 'EVENT_REMOVED', eventId: id, version, occurredAt: null, summary: null });
const emit = (update) => act(() => rt.created.at(-1).options.onUpdate(update));

const renderLoaded = async (items) => {
  searchEventsInBounds.mockResolvedValueOnce({ items, truncated: false, limit: 100 });
  render(
    <MemoryRouter>
      <EventDiscoveryPage mapsConfig={MAPS} realtimeConfig={LIVE} />
    </MemoryRouter>
  );
  await screen.findByText(items.length === 1 ? '1 event in this area' : `${items.length} events in this area`);
};

describe('EventDiscoveryPage live reconciliation', () => {
  beforeEach(() => {
    rt.created.length = 0;
    searchEventsInBounds.mockReset();
  });

  it('shows a newly published event inside the map area (AC 7)', async () => {
    await renderLoaded([ev(1, 'Alpha')]);
    emit(upsert(ev(3, 'Gamma')));
    expect(screen.getByText('marker-Gamma')).toBeInTheDocument();
    expect(screen.getByText('2 events in this area')).toBeInTheDocument();
    expect(searchEventsInBounds).toHaveBeenCalledTimes(1); // no refetch
  });

  it('ignores a published event outside the map area', async () => {
    await renderLoaded([ev(1, 'Alpha')]);
    emit(upsert(ev(4, 'Far away', 1, { latitude: -33.9, longitude: 18.4 })));
    expect(screen.queryByText('marker-Far away')).not.toBeInTheDocument();
    expect(screen.getByText('1 event in this area')).toBeInTheDocument();
  });

  it('updates the marker and the open card (AC 8)', async () => {
    await renderLoaded([ev(1, 'Alpha'), ev(2, 'Beta')]);
    await userEvent.click(screen.getByText('marker-Alpha'));
    expect(screen.getByTestId('event-info-card')).toHaveTextContent('Alpha');

    emit(upsert(ev(1, 'Alpha Live', 2, { venueName: 'New Venue' })));
    expect(screen.getByText('marker-Alpha Live')).toBeInTheDocument();
    expect(screen.queryByText('marker-Alpha')).not.toBeInTheDocument();
    const card = screen.getByTestId('event-info-card');
    expect(card).toHaveTextContent('Alpha Live');
    expect(card).toHaveTextContent('New Venue');
  });

  it('removes a cancelled event and closes its card (AC 9)', async () => {
    await renderLoaded([ev(1, 'Alpha'), ev(2, 'Beta')]);
    await userEvent.click(screen.getByText('marker-Beta'));
    expect(screen.getByTestId('event-info-card')).toBeInTheDocument();

    emit(removed(2, 2));
    expect(screen.queryByText('marker-Beta')).not.toBeInTheDocument();
    expect(screen.queryByTestId('event-info-card')).not.toBeInTheDocument();
    expect(screen.getByText('1 event in this area')).toBeInTheDocument();
  });

  it('ignores stale and duplicate messages', async () => {
    await renderLoaded([ev(1, 'Alpha', 3)]);
    emit(upsert(ev(1, 'Old title', 2)));
    emit(upsert(ev(1, 'Same version', 3)));
    emit(removed(1, 2));
    expect(screen.getByText('marker-Alpha')).toBeInTheDocument();
    expect(screen.queryByText('marker-Old title')).not.toBeInTheDocument();
    expect(screen.queryByText('marker-Same version')).not.toBeInTheDocument();
  });

  it('does not bring back a removed event with a late upsert', async () => {
    await renderLoaded([ev(1, 'Alpha', 1), ev(2, 'Beta', 1)]);
    emit(removed(1, 2));
    emit(upsert(ev(1, 'Alpha late', 2)));
    expect(screen.queryByText('marker-Alpha late')).not.toBeInTheDocument();
    expect(screen.getByText('1 event in this area')).toBeInTheDocument();
  });
});
