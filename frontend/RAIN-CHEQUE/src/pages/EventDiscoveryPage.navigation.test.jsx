import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Routes, Route, useParams } from 'react-router-dom';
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

const ev = (id, title) => ({
  id,
  title,
  category: 'Music',
  venueName: `Venue ${id}`,
  startTime: '2030-05-01T18:30:00Z',
  latitude: -26,
  longitude: 28,
  minPrice: 100,
  detailsPath: `/events/${id}`,
});

// Same path pattern as the details route in App.jsx.
const DetailsStub = () => {
  const { id } = useParams();
  return <div>{`Details for ${id}`}</div>;
};

describe('EventDiscoveryPage navigation to details', () => {
  it('opens the details route in the same tab from the info card', async () => {
    searchEventsInBounds.mockReset();
    searchEventsInBounds.mockResolvedValueOnce({ items: [ev(1, 'Alpha'), ev(2, 'Beta')], truncated: false, limit: 100 });
    render(
      <MemoryRouter initialEntries={['/discover']}>
        <Routes>
          <Route
            path="/discover"
            element={<EventDiscoveryPage mapsConfig={{ isMapsConfigured: true, apiKey: 'k', maxBoundsSpanDegrees: 5 }} />}
          />
          <Route path="/events/:id" element={<DetailsStub />} />
        </Routes>
      </MemoryRouter>
    );

    await userEvent.click(await screen.findByText('marker-Beta'));
    const link = screen.getByRole('link', { name: /view event/i });
    expect(link).not.toHaveAttribute('target');
    await userEvent.click(link);
    expect(await screen.findByText('Details for 2')).toBeInTheDocument();
  });
});
