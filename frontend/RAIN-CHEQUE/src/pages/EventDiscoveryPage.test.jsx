import { render, screen, act, fireEvent } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';
import EventDiscoveryPage from './EventDiscoveryPage';
import { searchEventsInBounds } from '../services/discoveryService';

const mapHooks = vi.hoisted(() => ({ onIdle: null }));

vi.mock('../services/discoveryService', async () => {
  const actual = await vi.importActual('../services/discoveryService');
  return { ...actual, searchEventsInBounds: vi.fn() };
});

vi.mock('@vis.gl/react-google-maps', () => ({
  APIProvider: ({ children }) => <div>{children}</div>,
  Map: ({ children, onIdle }) => {
    mapHooks.onIdle = onIdle;
    return <div data-testid="map">{children}</div>;
  },
  useApiLoadingStatus: () => 'LOADED',
  useMap: () => null,
  AdvancedMarker: () => null,
  Pin: () => null,
}));

vi.mock('../services/api', async () => {
  const actual = await vi.importActual('../services/api');
  return { ...actual, eventService: { ...actual.eventService, getCategories: vi.fn(() => Promise.resolve({ data: [] })) } };
});

const renderPage = (mapsConfig) =>
  render(
    <MemoryRouter>
      <EventDiscoveryPage mapsConfig={mapsConfig} />
    </MemoryRouter>
  );

describe('EventDiscoveryPage', () => {
  it('shows the heading', () => {
    renderPage({ isMapsConfigured: false });
    expect(screen.getByRole('heading', { level: 1, name: /event discovery/i })).toBeInTheDocument();
  });

  it('shows the missing-key notice with a link to /events', () => {
    renderPage({ isMapsConfigured: false });
    const notice = screen.getByRole('status');
    expect(notice).toHaveTextContent('Map unavailable: Google Maps key not configured');
    expect(notice).toHaveTextContent('VITE_GOOGLE_MAPS_API_KEY');
    expect(screen.getByRole('link', { name: /browse events list/i })).toHaveAttribute('href', '/events');
    expect(screen.queryByTestId('discovery-map-container')).not.toBeInTheDocument();
  });

  it('renders the map container and no notice when configured', () => {
    renderPage({ isMapsConfigured: true, apiKey: 'fake-key' });
    expect(screen.getByTestId('discovery-map-container')).toBeInTheDocument();
    expect(screen.getByTestId('map')).toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    expect(screen.queryByText(/fake-key/)).not.toBeInTheDocument();
  });

  describe('viewport debounce', () => {
    const config = { isMapsConfigured: true, apiKey: 'fake-key', boundsDebounceMs: 400, maxBoundsSpanDegrees: 5 };

    // Builds the event object DiscoveryMap's idle handler expects.
    const idleEvent = ({ north, south, east, west }) => ({
      map: {
        getBounds: () => ({
          getNorthEast: () => ({ lat: () => north, lng: () => east }),
          getSouthWest: () => ({ lat: () => south, lng: () => west }),
        }),
      },
    });
    const boundsAt = (n) => ({ north: -25 + n, south: -27 + n, east: 29 + n, west: 27 + n });
    const idle = (n) => act(() => { mapHooks.onIdle(idleEvent(boundsAt(n))); });
    const advance = (ms) => act(async () => { await vi.advanceTimersByTimeAsync(ms); });
    const item = (id) => ({ id, title: `E${id}`, latitude: -26, longitude: 28 });

    beforeEach(() => {
      vi.useFakeTimers();
      searchEventsInBounds.mockReset();
      searchEventsInBounds.mockResolvedValue({ items: [], truncated: false });
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    it('requests the first idle immediately', async () => {
      renderPage(config);
      idle(0);
      expect(searchEventsInBounds).toHaveBeenCalledTimes(1);
      expect(searchEventsInBounds.mock.calls[0][0]).toMatchObject(boundsAt(0));
      await advance(1000);
      expect(searchEventsInBounds).toHaveBeenCalledTimes(1);
    });

    it('collapses quick idles into one request with the last bounds after the delay', async () => {
      renderPage(config);
      idle(0);
      await advance(10);
      idle(1);
      await advance(100);
      idle(2);
      await advance(100);
      idle(3);
      expect(searchEventsInBounds).toHaveBeenCalledTimes(1);
      await advance(399);
      expect(searchEventsInBounds).toHaveBeenCalledTimes(1);
      await advance(1);
      expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
      expect(searchEventsInBounds.mock.calls[1][0]).toMatchObject(boundsAt(3));
    });

    it('does not re-request identical bounds', async () => {
      renderPage(config);
      idle(0);
      await advance(10);
      idle(0);
      await advance(1000);
      expect(searchEventsInBounds).toHaveBeenCalledTimes(1);
    });

    it('a filter change cancels a pending bounds request and requests immediately', async () => {
      renderPage(config);
      idle(0);
      await advance(10);
      idle(1);
      fireEvent.change(screen.getByLabelText('From'), { target: { value: '2030-01-01' } });
      expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
      // Uses the latest known bounds and the new filter.
      expect(searchEventsInBounds.mock.calls[1][0]).toMatchObject({ ...boundsAt(1) });
      expect(searchEventsInBounds.mock.calls[1][0].from).toBeTruthy();
      await advance(1000);
      expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
    });

    it('shows only the last bounds results when the first response is slow', async () => {
      let resolveFirst;
      searchEventsInBounds
        .mockReturnValueOnce(new Promise((res) => { resolveFirst = res; }))
        .mockResolvedValueOnce({ items: [item(2)], truncated: false });
      renderPage(config);
      idle(0);
      await advance(10);
      idle(1);
      await advance(400);
      expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
      expect(searchEventsInBounds.mock.calls[0][1].signal.aborted).toBe(true);
      expect(screen.getByText('1 event in this area')).toBeInTheDocument();
      await act(async () => { resolveFirst({ items: [item(1), item(3), item(4)], truncated: false }); });
      expect(screen.getByText('1 event in this area')).toBeInTheDocument();
    });
  });
});
