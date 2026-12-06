import { act, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

// Socket reconnect refetches the snapshot: FR-6, AC 10. Degraded state: FR-8.
const rt = vi.hoisted(() => ({ created: [] }));
const mocks = vi.hoisted(() => ({ autoIdle: { value: true }, idleCount: 0 }));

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

// Idle n reports bounds shifted by n * 0.5 degrees (a pan). Idle 0 is
// north -25, south -27, east 29, west 27.
const boundsForIdle = (n) => ({
  getNorthEast: () => ({ lat: () => -25 + n * 0.5, lng: () => 29 + n * 0.5 }),
  getSouthWest: () => ({ lat: () => -27 + n * 0.5, lng: () => 27 + n * 0.5 }),
});
const BOUNDS = { north: -25, south: -27, east: 29, west: 27 };
const BOUNDS_1 = { north: -24.5, south: -26.5, east: 29.5, west: 27.5 };

vi.mock('@vis.gl/react-google-maps', async () => {
  const React = await import('react');
  return {
    APIProvider: ({ children }) => <div>{children}</div>,
    Map: ({ children, onIdle }) => {
      const fire = () => {
        const b = boundsForIdle(mocks.idleCount++);
        onIdle({ map: { getBounds: () => b } });
      };
      React.useEffect(() => {
        if (mocks.autoIdle.value) fire();
        // eslint-disable-next-line react-hooks/exhaustive-deps
      }, []);
      return (
        <div data-testid="map">
          <button onClick={fire}>move-map</button>
          {children}
        </div>
      );
    },
    useApiLoadingStatus: () => 'LOADED',
    useMap: () => null,
    AdvancedMarker: React.forwardRef(({ title }, ref) => <span ref={ref}>{`marker-${title}`}</span>),
    Pin: () => null,
  };
});

vi.mock('../services/discoveryService', async () => {
  const actual = await vi.importActual('../services/discoveryService');
  return { ...actual, searchEventsInBounds: vi.fn() };
});

vi.mock('../services/api', async () => {
  const actual = await vi.importActual('../services/api');
  return {
    ...actual,
    eventService: { ...actual.eventService, getCategories: vi.fn(() => Promise.resolve({ data: ['Music', 'Sports'] })) },
  };
});

import { searchEventsInBounds } from '../services/discoveryService';
import EventDiscoveryPage from './EventDiscoveryPage';

const LIVE = { enabled: true, url: 'ws://localhost:8081/ws', reconnectDelayMs: 5000, maxReconnectDelayMs: 30000, heartbeatMs: 10000 };

const ev = (id, title, version = 1) => ({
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
});
const snapshot = (items) => ({ items, truncated: false, limit: 100 });
const countText = (n) => (n === 1 ? '1 event in this area' : `${n} events in this area`);

const client = () => rt.created.at(-1).options;
const emitStatus = (s) => act(() => client().onStatusChange(s));
const emit = (update) => act(() => client().onUpdate(update));
const connect = () => emitStatus('connected');
const dropAndReconnect = () => {
  emitStatus('disconnected');
  emitStatus('connected');
};
const lastQuery = () => searchEventsInBounds.mock.calls.at(-1)[0];

const renderPage = ({ boundsDebounceMs = 0 } = {}) =>
  render(
    <MemoryRouter>
      <EventDiscoveryPage
        mapsConfig={{ isMapsConfigured: true, apiKey: 'k', maxBoundsSpanDegrees: 5, boundsDebounceMs }}
        realtimeConfig={LIVE}
      />
    </MemoryRouter>
  );

// Renders, waits for the first idle snapshot and the categories, then
// reports the first socket connect.
const renderLoaded = async (items, options) => {
  searchEventsInBounds.mockResolvedValueOnce(snapshot(items));
  renderPage(options);
  await screen.findByText(countText(items.length));
  await screen.findByRole('option', { name: 'Music' });
  connect();
};

describe('EventDiscoveryPage reconnect refetch', () => {
  beforeEach(() => {
    rt.created.length = 0;
    mocks.autoIdle.value = true;
    mocks.idleCount = 0;
    searchEventsInBounds.mockReset();
  });

  it('does not refetch on the first connect', async () => {
    await renderLoaded([ev(1, 'Alpha')]);
    expect(searchEventsInBounds).toHaveBeenCalledTimes(1);
    expect(screen.getByTestId('discovery-live-status')).toHaveTextContent(/^Live$/);
  });

  it('refetches the same bounds with the current filters on reconnect, bypassing the duplicate skip', async () => {
    await renderLoaded([ev(1, 'Alpha')]);
    searchEventsInBounds.mockResolvedValue(snapshot([ev(1, 'Alpha')]));
    await userEvent.selectOptions(screen.getByLabelText('Category'), 'Music');
    expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
    await screen.findByText(`${countText(1)} · Music`);

    dropAndReconnect();
    expect(searchEventsInBounds).toHaveBeenCalledTimes(3);
    expect(lastQuery()).toEqual({ ...BOUNDS, category: 'Music' });
    expect(await screen.findByText('Reconnected. Map refreshed.')).toBeInTheDocument();

    // The note is dropped when the socket goes down again.
    emitStatus('disconnected');
    expect(screen.queryByText('Reconnected. Map refreshed.')).not.toBeInTheDocument();
    expect(screen.getByTestId('discovery-live-status')).toHaveTextContent('Moving the map still refreshes events.');
  });

  it('does not call the service when reconnecting before the map has bounds', async () => {
    mocks.autoIdle.value = false;
    renderPage();
    connect();
    dropAndReconnect();
    expect(searchEventsInBounds).not.toHaveBeenCalled();
    expect(screen.queryByText('Reconnected. Map refreshed.')).not.toBeInTheDocument();
  });

  it('does not call the service when reconnecting with an invalid date range', async () => {
    await renderLoaded([ev(1, 'Alpha')]);
    searchEventsInBounds.mockResolvedValue(snapshot([ev(1, 'Alpha')]));
    fireEvent.change(screen.getByLabelText('To'), { target: { value: '2030-12-22' } });
    fireEvent.change(screen.getByLabelText('From'), { target: { value: '2030-12-23' } });
    expect(screen.getByRole('alert')).toHaveTextContent("'From' must be on or before 'To'");
    const before = searchEventsInBounds.mock.calls.length;

    dropAndReconnect();
    expect(searchEventsInBounds).toHaveBeenCalledTimes(before);
  });

  it('cancels a pending debounced bounds request and refetches the latest viewport once', async () => {
    await renderLoaded([ev(1, 'Alpha')], { boundsDebounceMs: 150 });
    searchEventsInBounds.mockResolvedValue(snapshot([ev(1, 'Alpha')]));
    fireEvent.click(screen.getByText('move-map')); // debounced, not sent yet
    expect(searchEventsInBounds).toHaveBeenCalledTimes(1);

    dropAndReconnect();
    expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
    expect(lastQuery()).toEqual(BOUNDS_1);

    await act(() => new Promise((resolve) => setTimeout(resolve, 250)));
    expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
  });

  it('recovers a missed removal and a missed publish from the reconnect snapshot (AC 10)', async () => {
    await renderLoaded([ev(1, 'Alpha'), ev(2, 'Beta')]);
    emitStatus('disconnected');
    // While disconnected: Beta was cancelled, Gamma published, Alpha renamed.
    searchEventsInBounds.mockResolvedValueOnce(snapshot([ev(1, 'Alpha new', 2), ev(3, 'Gamma')]));
    emitStatus('connected');

    expect(await screen.findByText('marker-Gamma')).toBeInTheDocument();
    expect(screen.getByText('marker-Alpha new')).toBeInTheDocument();
    expect(screen.queryByText('marker-Beta')).not.toBeInTheDocument();
    expect(screen.getByText(countText(2))).toBeInTheDocument();
  });

  it('keeps the version map across a reconnect, so a removed event cannot come back', async () => {
    await renderLoaded([ev(1, 'Alpha'), ev(2, 'Beta')]);
    emit({ type: 'EVENT_REMOVED', eventId: 2, version: 2, occurredAt: null, summary: null });
    expect(screen.queryByText('marker-Beta')).not.toBeInTheDocument();

    searchEventsInBounds.mockResolvedValueOnce(snapshot([ev(1, 'Alpha')]));
    dropAndReconnect();
    await screen.findByText('Reconnected. Map refreshed.');

    // A late upsert at the removal's version would be added if the map were reset.
    const late = ev(2, 'Beta late', 2);
    emit({ type: 'EVENT_UPSERTED', eventId: 2, version: 2, occurredAt: null, summary: late });
    expect(screen.queryByText('marker-Beta late')).not.toBeInTheDocument();
    expect(screen.getByText(countText(1))).toBeInTheDocument();

    // A newer upsert still applies.
    emit({ type: 'EVENT_UPSERTED', eventId: 2, version: 3, occurredAt: null, summary: ev(2, 'Beta back', 3) });
    expect(screen.getByText('marker-Beta back')).toBeInTheDocument();
  });

  it('keeps loading events over HTTP when the map moves while the socket is down (FR-8)', async () => {
    await renderLoaded([ev(1, 'Alpha')]);
    emitStatus('disconnected');
    expect(screen.getByTestId('discovery-live-status')).toHaveTextContent('Live updates paused');

    searchEventsInBounds.mockResolvedValueOnce(snapshot([ev(5, 'Epsilon')]));
    fireEvent.click(screen.getByText('move-map'));

    expect(await screen.findByText('marker-Epsilon')).toBeInTheDocument();
    expect(screen.queryByText('marker-Alpha')).not.toBeInTheDocument();
    expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
    expect(lastQuery()).toEqual(BOUNDS_1);
    // Still degraded: no reconnect happened, so no refresh note.
    expect(screen.getByTestId('discovery-live-status')).toHaveTextContent('Live updates paused');
    expect(screen.queryByText('Reconnected. Map refreshed.')).not.toBeInTheDocument();
  });

  it('shows the error panel with Retry when the reconnect refetch fails', async () => {
    await renderLoaded([ev(1, 'Alpha')]);
    searchEventsInBounds.mockRejectedValueOnce(new Error('Network Error'));
    dropAndReconnect();

    const panel = await screen.findByRole('alert');
    expect(panel).toHaveTextContent("Can't reach the server");
    expect(screen.queryByText('Reconnected. Map refreshed.')).not.toBeInTheDocument();

    searchEventsInBounds.mockResolvedValueOnce(snapshot([ev(1, 'Alpha'), ev(4, 'Delta')]));
    await userEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(await screen.findByText('marker-Delta')).toBeInTheDocument();
    expect(lastQuery()).toEqual(BOUNDS);
  });
});
