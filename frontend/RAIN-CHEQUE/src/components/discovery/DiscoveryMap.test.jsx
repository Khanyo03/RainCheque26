import { act, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';
import { buildMapsConfig } from '../../config/mapsConfig';
import DiscoveryMap, { boundsToObject, MAP_ERROR_MESSAGE, MAP_AUTH_ERROR_MESSAGE } from './DiscoveryMap';

const mocks = vi.hoisted(() => ({
  apiProviderProps: null,
  mapProps: null,
  status: 'LOADED',
}));

vi.mock('@vis.gl/react-google-maps', () => ({
  APIProvider: (props) => {
    mocks.apiProviderProps = props;
    return <div data-testid="api-provider">{props.children}</div>;
  },
  Map: (props) => {
    mocks.mapProps = props;
    return <div data-testid="map">{props.children}</div>;
  },
  useApiLoadingStatus: () => mocks.status,
}));

const fakeBounds = (n, s, e, w) => ({
  getNorthEast: () => ({ lat: () => n, lng: () => e }),
  getSouthWest: () => ({ lat: () => s, lng: () => w }),
});

const renderMap = (config, props = {}) =>
  render(
    <MemoryRouter>
      <DiscoveryMap mapsConfig={config} {...props} />
    </MemoryRouter>
  );

describe('boundsToObject', () => {
  it('converts LatLngBounds-like objects to plain numbers', () => {
    expect(boundsToObject(fakeBounds(-25, -27, 29, 27))).toEqual({
      north: -25,
      south: -27,
      east: 29,
      west: 27,
    });
  });

  it('returns null for missing bounds', () => {
    expect(boundsToObject(undefined)).toBeNull();
    expect(boundsToObject(null)).toBeNull();
  });
});

describe('DiscoveryMap', () => {
  beforeEach(() => {
    mocks.apiProviderProps = null;
    mocks.mapProps = null;
    mocks.status = 'LOADED';
  });

  it('gives Map an id and Johannesburg defaults, and does not render its own APIProvider', () => {
    renderMap(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: 'test-key' }));
    expect(mocks.apiProviderProps).toBeNull();
    expect(screen.queryByTestId('api-provider')).not.toBeInTheDocument();
    expect(mocks.mapProps.id).toBe('discovery-map');
    expect(mocks.mapProps.defaultCenter).toEqual({ lat: -26.2041, lng: 28.0473 });
    expect(mocks.mapProps.defaultZoom).toBe(11);
    expect(mocks.mapProps.mapId).toBe('DEMO_MAP_ID');
    expect(mocks.mapProps.gestureHandling).toBe('cooperative');
    expect(mocks.mapProps).not.toHaveProperty('center');
    expect(mocks.mapProps).not.toHaveProperty('zoom');
  });

  it('uses a custom centre and zoom from config', () => {
    renderMap(
      buildMapsConfig({
        VITE_GOOGLE_MAPS_API_KEY: 'k',
        VITE_MAP_DEFAULT_LAT: '-33.9249',
        VITE_MAP_DEFAULT_LNG: '18.4241',
        VITE_MAP_DEFAULT_ZOOM: '8',
      })
    );
    expect(mocks.mapProps.defaultCenter).toEqual({ lat: -33.9249, lng: 18.4241 });
    expect(mocks.mapProps.defaultZoom).toBe(8);
  });

  it('reports plain-number bounds on idle', () => {
    const onBoundsChanged = vi.fn();
    renderMap(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: 'k' }), { onBoundsChanged });
    mocks.mapProps.onIdle({ map: { getBounds: () => fakeBounds(-25, -27, 29, 27) } });
    expect(onBoundsChanged).toHaveBeenCalledWith({ north: -25, south: -27, east: 29, west: 27 });
  });

  it('does not call back when bounds are unavailable', () => {
    const onBoundsChanged = vi.fn();
    renderMap(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: 'k' }), { onBoundsChanged });
    mocks.mapProps.onIdle({ map: { getBounds: () => undefined } });
    expect(onBoundsChanged).not.toHaveBeenCalled();
  });

  it('renders children inside the map', () => {
    renderMap(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: 'k' }), { children: <span>marker</span> });
    expect(screen.getByTestId('map')).toHaveTextContent('marker');
  });

  it.each([
    ['FAILED', MAP_ERROR_MESSAGE],
    ['AUTH_FAILURE', MAP_AUTH_ERROR_MESSAGE],
  ])('shows the error state when status is %s', (status, message) => {
    mocks.status = status;
    renderMap(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: 'k' }));
    expect(screen.getByRole('alert')).toHaveTextContent(message);
    expect(screen.getByRole('link', { name: /browse events list/i })).toHaveAttribute('href', '/events');
    expect(screen.queryByTestId('map')).not.toBeInTheDocument();
  });

  describe('gm_authFailure', () => {
    afterEach(() => {
      delete window.gm_authFailure;
    });

    it('switches to the key-rejected state when Google calls gm_authFailure', () => {
      renderMap(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: 'secret-looking-key-123' }));
      expect(screen.getByTestId('map')).toBeInTheDocument();
      act(() => window.gm_authFailure());
      expect(screen.getByRole('alert')).toHaveTextContent(MAP_AUTH_ERROR_MESSAGE);
      expect(screen.queryByTestId('map')).not.toBeInTheDocument();
      expect(document.body.textContent).not.toContain('secret-looking-key-123');
    });

    it('chains and restores a pre-existing handler on unmount', () => {
      const previous = vi.fn();
      window.gm_authFailure = previous;
      const { unmount } = renderMap(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: 'k' }));
      expect(window.gm_authFailure).not.toBe(previous);
      act(() => window.gm_authFailure());
      expect(previous).toHaveBeenCalledTimes(1);
      unmount();
      expect(window.gm_authFailure).toBe(previous);
    });

    it('removes its handler on unmount when none existed', () => {
      const { unmount } = renderMap(buildMapsConfig({ VITE_GOOGLE_MAPS_API_KEY: 'k' }));
      expect(typeof window.gm_authFailure).toBe('function');
      unmount();
      expect(window.gm_authFailure).toBeUndefined();
    });
  });
});
