import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

const mapBounds = {
  getNorthEast: () => ({ lat: () => -25, lng: () => 29 }),
  getSouthWest: () => ({ lat: () => -27, lng: () => 27 }),
};

vi.mock('@vis.gl/react-google-maps', async () => {
  const React = await import('react');
  return {
    APIProvider: ({ children }) => <div>{children}</div>,
    Map: ({ children, onIdle }) => {
      React.useEffect(() => {
        onIdle({ map: { getBounds: () => mapBounds } });
        // eslint-disable-next-line react-hooks/exhaustive-deps
      }, []);
      return <div data-testid="map">{children}</div>;
    },
    useApiLoadingStatus: () => 'LOADED',
    useMap: () => null,
    AdvancedMarker: () => null,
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

const renderPage = () =>
  render(
    <MemoryRouter>
      <EventDiscoveryPage mapsConfig={{ isMapsConfigured: true, apiKey: 'k', maxBoundsSpanDegrees: 5 }} />
    </MemoryRouter>
  );

describe('EventDiscoveryPage snapshot', () => {
  beforeEach(() => {
    searchEventsInBounds.mockReset();
  });

  it('requests events for the map bounds and shows the summary', async () => {
    searchEventsInBounds.mockResolvedValue({ items: [{ id: 1 }, { id: 2 }], truncated: false, limit: 100 });
    renderPage();
    expect(await screen.findByText('2 events in this area')).toBeInTheDocument();
    expect(searchEventsInBounds.mock.calls[0][0]).toEqual({ north: -25, south: -27, east: 29, west: 27 });
    expect(screen.queryByText(/zoom in for more/i)).not.toBeInTheDocument();
  });

  it('shows the truncation note', async () => {
    searchEventsInBounds.mockResolvedValue({ items: [{ id: 1 }], truncated: true, limit: 100 });
    renderPage();
    expect(await screen.findByText(/Showing first 100, zoom in for more/)).toBeInTheDocument();
  });

  it('shows an error message without crashing', async () => {
    searchEventsInBounds.mockImplementation(() =>
      Promise.reject(Object.assign(new Error('Request failed'), { response: { status: 500, data: { message: 'boom' } } }))
    );
    renderPage();
    expect(await screen.findByText('boom')).toBeInTheDocument();
  });
});
