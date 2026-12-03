import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

const mocks = vi.hoisted(() => ({ getCategories: vi.fn(), autoIdle: { value: true }, idleCount: 0 }));

// Each idle reports bounds shifted by 0.5 degrees more than the last, like a
// real pan. Identical bounds would be skipped as duplicates by the page.
const boundsForIdle = (n) => ({
  getNorthEast: () => ({ lat: () => -25 + n * 0.5, lng: () => 29 + n * 0.5 }),
  getSouthWest: () => ({ lat: () => -27 + n * 0.5, lng: () => 27 + n * 0.5 }),
});
const BOUNDS = { north: -25, south: -27, east: 29, west: 27 };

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
  return { ...actual, eventService: { ...actual.eventService, getCategories: mocks.getCategories } };
});

import { searchEventsInBounds } from '../services/discoveryService';
import EventDiscoveryPage from './EventDiscoveryPage';

const localFrom = (y, m, d) => new Date(y, m, d, 0, 0, 0, 0).toISOString();
const localTo = (y, m, d) => new Date(y, m, d, 23, 59, 59, 999).toISOString();

const renderPage = () =>
  render(
    <MemoryRouter>
      <EventDiscoveryPage
        mapsConfig={{ isMapsConfigured: true, apiKey: 'k', maxBoundsSpanDegrees: 5, boundsDebounceMs: 0 }}
      />
    </MemoryRouter>
  );

const lastQuery = () => searchEventsInBounds.mock.calls[searchEventsInBounds.mock.calls.length - 1][0];

// Renders, waits for the initial idle request and the categories to load.
const renderReady = async () => {
  renderPage();
  expect(await screen.findByText('2 events in this area')).toBeInTheDocument();
  await screen.findByRole('option', { name: 'Music' });
  expect(searchEventsInBounds).toHaveBeenCalledTimes(1);
  expect(lastQuery()).toEqual(BOUNDS);
};

describe('EventDiscoveryPage filters', () => {
  beforeEach(() => {
    mocks.autoIdle.value = true;
    mocks.idleCount = 0;
    searchEventsInBounds.mockReset();
    searchEventsInBounds.mockResolvedValue({ items: [{ id: 1 }, { id: 2 }], truncated: false, limit: 100 });
    mocks.getCategories.mockReset();
    mocks.getCategories.mockResolvedValue({ data: ['Music', 'Sports'] });
  });

  it('fetches categories once on mount', async () => {
    await renderReady();
    expect(mocks.getCategories).toHaveBeenCalledTimes(1);
  });

  it('re-requests with the same bounds plus category when a category is chosen', async () => {
    await renderReady();
    await userEvent.selectOptions(screen.getByLabelText('Category'), 'Music');
    expect(searchEventsInBounds).toHaveBeenCalledTimes(2);
    expect(lastQuery()).toEqual({ ...BOUNDS, category: 'Music' });
    expect(await screen.findByText('2 events in this area · Music')).toBeInTheDocument();
  });

  it('sends local start/end of day as ISO from/to when dates are set', async () => {
    await renderReady();
    fireEvent.change(screen.getByLabelText('From'), { target: { value: '2030-12-20' } });
    expect(lastQuery()).toEqual({ ...BOUNDS, from: localFrom(2030, 11, 20) });
    fireEvent.change(screen.getByLabelText('To'), { target: { value: '2030-12-22' } });
    expect(lastQuery()).toEqual({ ...BOUNDS, from: localFrom(2030, 11, 20), to: localTo(2030, 11, 22) });
  });

  it('sends category and dates together, and uses them on later map moves', async () => {
    await renderReady();
    await userEvent.selectOptions(screen.getByLabelText('Category'), 'Sports');
    fireEvent.change(screen.getByLabelText('From'), { target: { value: '2030-12-20' } });
    fireEvent.change(screen.getByLabelText('To'), { target: { value: '2030-12-22' } });
    const expected = { ...BOUNDS, category: 'Sports', from: localFrom(2030, 11, 20), to: localTo(2030, 11, 22) };
    expect(lastQuery()).toEqual(expected);
    expect(await screen.findByText('2 events in this area · Sports · 20–22 Dec')).toBeInTheDocument();

    const before = searchEventsInBounds.mock.calls.length;
    await userEvent.click(screen.getByText('move-map'));
    await waitFor(() => expect(searchEventsInBounds).toHaveBeenCalledTimes(before + 1));
    // New (shifted) bounds, same filters.
    expect(lastQuery()).toEqual({
      ...expected,
      north: BOUNDS.north + 0.5,
      south: BOUNDS.south + 0.5,
      east: BOUNDS.east + 0.5,
      west: BOUNDS.west + 0.5,
    });
  });

  it('clearing re-requests without filters', async () => {
    await renderReady();
    await userEvent.selectOptions(screen.getByLabelText('Category'), 'Music');
    await userEvent.click(screen.getByRole('button', { name: /clear filters/i }));
    expect(lastQuery()).toEqual(BOUNDS);
    expect(screen.getByLabelText('Category')).toHaveValue('');
    expect(screen.getByRole('button', { name: /clear filters/i })).toBeDisabled();
  });

  it('sends no request for an invalid range and shows the inline error', async () => {
    await renderReady();
    fireEvent.change(screen.getByLabelText('To'), { target: { value: '2030-12-22' } });
    const before = searchEventsInBounds.mock.calls.length;
    fireEvent.change(screen.getByLabelText('From'), { target: { value: '2030-12-23' } });
    expect(screen.getByRole('alert')).toHaveTextContent("'From' must be on or before 'To'");
    await userEvent.click(screen.getByText('move-map'));
    // Let the zero-delay debounce timer fire before asserting nothing was sent.
    await new Promise((r) => setTimeout(r, 20));
    expect(searchEventsInBounds).toHaveBeenCalledTimes(before);
  });

  it('only stores filters before the map has idled, then applies them on idle', async () => {
    mocks.autoIdle.value = false;
    renderPage();
    await screen.findByRole('option', { name: 'Music' });
    await userEvent.selectOptions(screen.getByLabelText('Category'), 'Music');
    expect(searchEventsInBounds).not.toHaveBeenCalled();
    await userEvent.click(screen.getByText('move-map'));
    expect(searchEventsInBounds).toHaveBeenCalledTimes(1);
    expect(lastQuery()).toEqual({ ...BOUNDS, category: 'Music' });
  });

  it('keeps working with "All categories" when loading categories fails', async () => {
    mocks.getCategories.mockRejectedValue(new Error('down'));
    renderPage();
    expect(await screen.findByText(/couldn't load categories/i)).toBeInTheDocument();
    expect(await screen.findByText('2 events in this area')).toBeInTheDocument();
    const select = screen.getByLabelText('Category');
    expect(select.querySelectorAll('option')).toHaveLength(1);
    fireEvent.change(screen.getByLabelText('From'), { target: { value: '2030-12-20' } });
    await waitFor(() => expect(lastQuery()).toEqual({ ...BOUNDS, from: localFrom(2030, 11, 20) }));
  });
});
