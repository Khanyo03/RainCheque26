import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

const mocks = vi.hoisted(() => ({ map: null }));

const mapBounds = {
  getNorthEast: () => ({ lat: () => -25, lng: () => 29 }),
  getSouthWest: () => ({ lat: () => -27, lng: () => 27 }),
};
const bigBounds = {
  getNorthEast: () => ({ lat: () => -10, lng: () => 40 }),
  getSouthWest: () => ({ lat: () => -35, lng: () => 10 }),
};
const BOUNDS = { north: -25, south: -27, east: 29, west: 27 };

vi.mock('@vis.gl/react-google-maps', async () => {
  const React = await import('react');
  return {
    APIProvider: ({ children }) => <div>{children}</div>,
    Map: ({ children, onIdle, defaultZoom }) => {
      React.useEffect(() => {
        onIdle({ map: { getBounds: () => (defaultZoom === 'big' ? bigBounds : mapBounds) } });
        // eslint-disable-next-line react-hooks/exhaustive-deps
      }, []);
      return <div data-testid="map">{children}</div>;
    },
    useApiLoadingStatus: () => 'LOADED',
    // Only the Near me button asks for the map by id; EventMarkers (no id) gets null.
    useMap: (id) => (id === 'discovery-map' ? mocks.map : null),
    AdvancedMarker: () => null,
    Pin: () => null,
  };
});

// Safety net: never construct a real clusterer (needs the `google` global).
vi.mock('@googlemaps/markerclusterer', () => ({
  MarkerClusterer: class {
    addMarker() {}
    addMarkers() {}
    removeMarker() {}
    clearMarkers() {}
    setMap() {}
  },
}));

vi.mock('../services/discoveryService', async () => {
  const actual = await vi.importActual('../services/discoveryService');
  return { ...actual, searchEventsInBounds: vi.fn() };
});

vi.mock('../services/api', async () => {
  const actual = await vi.importActual('../services/api');
  return {
    ...actual,
    eventService: { ...actual.eventService, getCategories: vi.fn(() => Promise.resolve({ data: ['Music'] })) },
  };
});

import { searchEventsInBounds } from '../services/discoveryService';
import EventDiscoveryPage from './EventDiscoveryPage';

const renderPage = (extra = {}) =>
  render(
    <MemoryRouter>
      <EventDiscoveryPage
        mapsConfig={{ isMapsConfigured: true, apiKey: 'k', maxBoundsSpanDegrees: 5, boundsDebounceMs: 0, ...extra }}
      />
    </MemoryRouter>
  );

const httpError = (status, message) =>
  Object.assign(new Error('Request failed'), { response: { status, data: { message } } });

describe('EventDiscoveryPage states', () => {
  beforeEach(() => {
    searchEventsInBounds.mockReset();
  });

  it('shows a loading badge while a request is pending', async () => {
    let resolve;
    searchEventsInBounds.mockImplementation(() => new Promise((r) => (resolve = r)));
    renderPage();
    expect(await screen.findByText('Loading events…')).toBeInTheDocument();
    resolve({ items: [{ id: 1 }], truncated: false, limit: 100 });
    await waitFor(() => expect(screen.queryByText('Loading events…')).not.toBeInTheDocument());
  });

  it('shows the empty state without filters', async () => {
    searchEventsInBounds.mockResolvedValue({ items: [], truncated: false, limit: 100 });
    renderPage();
    expect(await screen.findByText('No events in this area')).toBeInTheDocument();
    expect(screen.getByText('Try zooming out or moving the map')).toBeInTheDocument();
    const overlay = screen.getByTestId('discovery-empty-state');
    expect(within(overlay).queryByRole('button', { name: 'Clear filters' })).not.toBeInTheDocument();
  });

  it('shows a filter-aware empty state and clears filters', async () => {
    searchEventsInBounds.mockResolvedValue({ items: [], truncated: false, limit: 100 });
    renderPage();
    await screen.findByText('No events in this area');
    await screen.findByRole('option', { name: 'Music' });
    await userEvent.selectOptions(screen.getByLabelText('Category'), 'Music');
    expect(await screen.findByText('No events match your filters in this area')).toBeInTheDocument();
    expect(searchEventsInBounds.mock.calls.at(-1)[0]).toEqual({ ...BOUNDS, category: 'Music' });

    const calls = searchEventsInBounds.mock.calls.length;
    const overlay = screen.getByTestId('discovery-empty-state');
    await userEvent.click(within(overlay).getByRole('button', { name: 'Clear filters' }));
    expect(await screen.findByText('No events in this area')).toBeInTheDocument();
    expect(searchEventsInBounds.mock.calls.length).toBeGreaterThan(calls);
    expect(searchEventsInBounds.mock.calls.at(-1)[0]).toEqual(BOUNDS);
  });

  it.each([
    ['network', null, "Can't reach the server"],
    ['server', httpError(500, 'boom'), 'Something went wrong loading events'],
    ['validation', httpError(400, 'Bad bounds'), 'Bad bounds'],
  ])('shows the %s error and Retry re-requests with the same query', async (kind, err, text) => {
    searchEventsInBounds.mockImplementation(() =>
      Promise.reject(err || Object.assign(new Error('Network Error'), { request: {} }))
    );
    renderPage();
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent(text);

    const first = searchEventsInBounds.mock.calls[0][0];
    searchEventsInBounds.mockResolvedValue({ items: [{ id: 1 }], truncated: false, limit: 100 });
    await userEvent.click(screen.getByRole('button', { name: 'Retry' }));
    await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument());
    expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
    expect(searchEventsInBounds.mock.calls[1][0]).toEqual(first);
    expect(kind).toBeTruthy();
  });

  it('shows the zoom-in overlay when the area is too large', async () => {
    searchEventsInBounds.mockResolvedValue({ items: [], truncated: false, limit: 100 });
    renderPage({ defaultZoom: 'big' });
    expect(await screen.findByText('Zoom in to see events')).toBeInTheDocument();
    expect(searchEventsInBounds).not.toHaveBeenCalled();
  });
});

describe('EventDiscoveryPage near me', () => {
  const original = Object.getOwnPropertyDescriptor(navigator, 'geolocation');

  const setGeo = (value) =>
    Object.defineProperty(navigator, 'geolocation', { value, configurable: true });

  beforeEach(() => {
    searchEventsInBounds.mockReset();
    searchEventsInBounds.mockResolvedValue({ items: [{ id: 1 }], truncated: false, limit: 100 });
    mocks.map = { panTo: vi.fn(), setZoom: vi.fn() };
  });

  afterEach(() => {
    if (original) Object.defineProperty(navigator, 'geolocation', original);
    else delete navigator.geolocation;
    mocks.map = null;
  });

  it('is hidden without navigator.geolocation', async () => {
    setGeo(undefined);
    renderPage();
    expect(navigator.geolocation).toBeUndefined();
    await screen.findByText('1 event in this area');
    expect(screen.queryByRole('button', { name: /near me/i })).not.toBeInTheDocument();
  });

  it('does not request the position on load and pans the map on success', async () => {
    const getCurrentPosition = vi.fn((ok) => ok({ coords: { latitude: -26.2, longitude: 28.0 } }));
    setGeo({ getCurrentPosition });
    renderPage();
    const button = await screen.findByRole('button', { name: /near me/i });
    expect(getCurrentPosition).not.toHaveBeenCalled();
    await userEvent.click(button);
    expect(getCurrentPosition).toHaveBeenCalledTimes(1);
    expect(getCurrentPosition.mock.calls[0][2]).toMatchObject({ timeout: 10000 });
    expect(mocks.map.panTo).toHaveBeenCalledWith({ lat: -26.2, lng: 28.0 });
    expect(mocks.map.setZoom).toHaveBeenCalledWith(13);
  });

  it('shows a dismissible note and hides the button when denied', async () => {
    setGeo({ getCurrentPosition: (ok, fail) => fail({ code: 1 }) });
    renderPage();
    await userEvent.click(await screen.findByRole('button', { name: /near me/i }));
    expect(await screen.findByText('Location permission denied. Showing the default area.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /near me/i })).not.toBeInTheDocument();
    expect(mocks.map.panTo).not.toHaveBeenCalled();
    await userEvent.click(screen.getByRole('button', { name: /dismiss location message/i }));
    expect(screen.queryByText(/permission denied/i)).not.toBeInTheDocument();
  });

  it('shows a message on timeout and keeps the button', async () => {
    setGeo({ getCurrentPosition: (ok, fail) => fail({ code: 3 }) });
    renderPage();
    await userEvent.click(await screen.findByRole('button', { name: /near me/i }));
    expect(await screen.findByText("Couldn't get your location.")).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /near me/i })).toBeInTheDocument();
  });
});
