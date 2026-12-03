import { render, screen, act } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

const mocks = vi.hoisted(() => ({
  placesLib: null,
  map: null,
  lastElement: null,
  lastOptions: null,
  apiKey: null,
}));

vi.mock('@vis.gl/react-google-maps', () => ({
  APIProvider: (props) => {
    mocks.apiKey = props.apiKey;
    return <div data-testid="api-provider">{props.children}</div>;
  },
  Map: ({ children }) => <div data-testid="map">{children}</div>,
  useApiLoadingStatus: () => 'LOADED',
  // Only the Places search asks for the map by id; EventMarkers (no id) gets null
  // so it does not construct a real MarkerClusterer.
  useMap: (id) => (id === 'discovery-map' ? mocks.map : null),
  useMapsLibrary: () => mocks.placesLib,
  AdvancedMarker: () => null,
  Pin: () => null,
}));

vi.mock('../../services/discoveryService', async () => {
  const actual = await vi.importActual('../../services/discoveryService');
  return { ...actual, searchEventsInBounds: vi.fn().mockResolvedValue({ items: [], truncated: false, limit: 100 }) };
});

import EventDiscoveryPage from '../../pages/EventDiscoveryPage';
import PlaceSearch, {
  handlePlaceSelect,
  locationToObject,
  moveMapToPlace,
  placeToTarget,
  viewportToObject,
} from './PlaceSearch';

const renderPage = (mapsConfig) =>
  render(
    <MemoryRouter>
      <EventDiscoveryPage mapsConfig={mapsConfig} />
    </MemoryRouter>
  );

const fakeLatLng = (lat, lng) => ({ lat: () => lat, lng: () => lng });
const fakeBounds = (n, s, e, w) => ({
  getNorthEast: () => fakeLatLng(n, e),
  getSouthWest: () => fakeLatLng(s, w),
});

describe('PlaceSearch conversion helpers', () => {
  it('converts LatLng-like and literal locations to plain numbers', () => {
    expect(locationToObject(fakeLatLng(-26.2, 28.04))).toEqual({ lat: -26.2, lng: 28.04 });
    expect(locationToObject({ lat: -26.2, lng: 28.04 })).toEqual({ lat: -26.2, lng: 28.04 });
    expect(locationToObject(null)).toBeNull();
    expect(locationToObject({ lat: 'x', lng: 1 })).toBeNull();
  });

  it('converts LatLngBounds-like and literal viewports to plain numbers', () => {
    const expected = { north: -25, south: -27, east: 29, west: 27 };
    expect(viewportToObject(fakeBounds(-25, -27, 29, 27))).toEqual(expected);
    expect(viewportToObject(expected)).toEqual(expected);
    expect(viewportToObject(undefined)).toBeNull();
  });

  it('builds a target with only the parts present', () => {
    expect(placeToTarget({ location: fakeLatLng(1, 2) })).toEqual({ location: { lat: 1, lng: 2 } });
    expect(placeToTarget({ viewport: fakeBounds(2, 1, 4, 3), location: fakeLatLng(1, 2) })).toEqual({
      viewport: { north: 2, south: 1, east: 4, west: 3 },
      location: { lat: 1, lng: 2 },
    });
    expect(placeToTarget({})).toBeNull();
  });
});

describe('moveMapToPlace', () => {
  const makeMap = () => ({ fitBounds: vi.fn(), panTo: vi.fn(), setZoom: vi.fn() });

  it('fits bounds when there is a viewport', () => {
    const map = makeMap();
    const viewport = { north: 2, south: 1, east: 4, west: 3 };
    moveMapToPlace(map, { viewport, location: { lat: 1, lng: 2 } });
    expect(map.fitBounds).toHaveBeenCalledWith(viewport);
    expect(map.panTo).not.toHaveBeenCalled();
  });

  it('pans and zooms to 14 when there is only a location', () => {
    const map = makeMap();
    moveMapToPlace(map, { location: { lat: 1, lng: 2 } });
    expect(map.panTo).toHaveBeenCalledWith({ lat: 1, lng: 2 });
    expect(map.setZoom).toHaveBeenCalledWith(14);
    expect(map.fitBounds).not.toHaveBeenCalled();
  });

  it('does nothing without a map', () => {
    expect(() => moveMapToPlace(null, { location: { lat: 1, lng: 2 } })).not.toThrow();
  });
});

describe('handlePlaceSelect', () => {
  it('fetches location and viewport fields, then reports plain numbers', async () => {
    const place = { viewport: fakeBounds(2, 1, 4, 3), location: fakeLatLng(1, 2), fetchFields: vi.fn().mockResolvedValue() };
    const onPlaceSelected = vi.fn();
    await handlePlaceSelect({ placePrediction: { toPlace: () => place } }, onPlaceSelected);
    expect(place.fetchFields).toHaveBeenCalledWith({ fields: ['location', 'viewport'] });
    expect(onPlaceSelected).toHaveBeenCalledWith({
      viewport: { north: 2, south: 1, east: 4, west: 3 },
      location: { lat: 1, lng: 2 },
    });
  });
});

describe('PlaceSearch in the discovery page', () => {
  beforeEach(() => {
    mocks.placesLib = null;
    mocks.map = null;
    mocks.lastElement = null;
    mocks.lastOptions = null;
    mocks.apiKey = null;
  });

  it('is not rendered when placesEnabled is false', () => {
    renderPage({ isMapsConfigured: true, apiKey: 'k', placesEnabled: false });
    expect(screen.queryByRole('search')).not.toBeInTheDocument();
  });

  it('is not rendered without a key, and no APIProvider is used', () => {
    renderPage({ isMapsConfigured: false, placesEnabled: true });
    expect(screen.queryByRole('search')).not.toBeInTheDocument();
    expect(screen.queryByTestId('api-provider')).not.toBeInTheDocument();
  });

  it('shares one APIProvider and renders the labelled search when enabled', () => {
    renderPage({ isMapsConfigured: true, apiKey: 'k', placesEnabled: true });
    expect(mocks.apiKey).toBe('k');
    expect(screen.getAllByTestId('api-provider')).toHaveLength(1);
    expect(screen.getByRole('search', { name: 'Search location' })).toBeInTheDocument();
    // Library not loaded yet: disabled input.
    expect(screen.getByLabelText('Search location', { selector: 'input' })).toBeDisabled();
  });

  it('moves the map when the Places element fires gmp-select', async () => {
    mocks.map = { fitBounds: vi.fn(), panTo: vi.fn(), setZoom: vi.fn() };
    mocks.placesLib = {
      PlaceAutocompleteElement: function PlaceAutocompleteElement(options) {
        mocks.lastOptions = options;
        mocks.lastElement = document.createElement('div');
        return mocks.lastElement;
      },
    };
    renderPage({ isMapsConfigured: true, apiKey: 'k', placesEnabled: true });
    expect(mocks.lastOptions).toEqual({ includedRegionCodes: ['za'] });
    expect(mocks.lastElement).toHaveAttribute('aria-label', 'Search location');

    const place = { viewport: fakeBounds(2, 1, 4, 3), fetchFields: vi.fn().mockResolvedValue() };
    await act(async () => {
      const event = new Event('gmp-select');
      event.placePrediction = { toPlace: () => place };
      mocks.lastElement.dispatchEvent(event);
    });
    expect(mocks.map.fitBounds).toHaveBeenCalledWith({ north: 2, south: 1, east: 4, west: 3 });
  });

  it('PlaceSearch alone forwards the selected target', async () => {
    mocks.placesLib = {
      PlaceAutocompleteElement: function PlaceAutocompleteElement() {
        mocks.lastElement = document.createElement('div');
        return mocks.lastElement;
      },
    };
    const onPlaceSelected = vi.fn();
    render(<PlaceSearch onPlaceSelected={onPlaceSelected} />);
    const place = { location: fakeLatLng(1, 2), fetchFields: vi.fn().mockResolvedValue() };
    await act(async () => {
      const event = new Event('gmp-select');
      event.placePrediction = { toPlace: () => place };
      mocks.lastElement.dispatchEvent(event);
    });
    expect(onPlaceSelected).toHaveBeenCalledWith({ location: { lat: 1, lng: 2 } });
  });
});
