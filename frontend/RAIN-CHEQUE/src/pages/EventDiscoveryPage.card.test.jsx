import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

// Each idle reports bounds shifted by 0.5 degrees more than the last, like a
// real pan. Identical bounds would be skipped as duplicates by the page.
const mocks = vi.hoisted(() => ({ idleCount: 0 }));
const boundsForIdle = (n) => ({
  getNorthEast: () => ({ lat: () => -25 + n * 0.5, lng: () => 29 + n * 0.5 }),
  getSouthWest: () => ({ lat: () => -27 + n * 0.5, lng: () => 27 + n * 0.5 }),
});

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
        fire();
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

describe('EventDiscoveryPage info card', () => {
  beforeEach(() => {
    mocks.idleCount = 0;
    searchEventsInBounds.mockReset();
    searchEventsInBounds.mockResolvedValueOnce({ items: [ev(1, 'Alpha'), ev(2, 'Beta')], truncated: false, limit: 100 });
    render(
      <MemoryRouter>
        <EventDiscoveryPage
          mapsConfig={{ isMapsConfigured: true, apiKey: 'k', maxBoundsSpanDegrees: 5, boundsDebounceMs: 0 }}
        />
      </MemoryRouter>
    );
  });

  it('shows the card for the clicked marker and hides it on close', async () => {
    await userEvent.click(await screen.findByText('marker-Beta'));
    expect(screen.getByTestId('event-info-card')).toHaveTextContent('Beta');
    expect(screen.getByRole('link', { name: /view event/i })).toHaveAttribute('href', '/events/2');
    await userEvent.click(screen.getByRole('button', { name: /close event card/i }));
    expect(screen.queryByTestId('event-info-card')).not.toBeInTheDocument();
  });

  it('closes the card on Escape', async () => {
    await userEvent.click(await screen.findByText('marker-Alpha'));
    await userEvent.keyboard('{Escape}');
    expect(screen.queryByTestId('event-info-card')).not.toBeInTheDocument();
  });

  it('removes the card when updated items no longer include the selected event', async () => {
    await userEvent.click(await screen.findByText('marker-Beta'));
    expect(screen.getByTestId('event-info-card')).toBeInTheDocument();
    searchEventsInBounds.mockResolvedValueOnce({ items: [ev(1, 'Alpha')], truncated: false, limit: 100 });
    await userEvent.click(screen.getByText('move-map'));
    expect(await screen.findByText('1 event in this area')).toBeInTheDocument();
    expect(screen.queryByTestId('event-info-card')).not.toBeInTheDocument();
  });
});
