import React from 'react';
import { render, screen, waitFor, act } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { vi } from 'vitest';

const mocks = vi.hoisted(() => ({ map: null }));

vi.mock('@vis.gl/react-google-maps', () => ({ useMap: () => mocks.map }));
vi.mock('./DiscoveryMap', () => ({ DISCOVERY_MAP_ID: 'discovery-map' }));

import NearMeButton, {
  NEAR_ME_ZOOM,
  GEOLOCATION_OPTIONS,
  DENIED_MESSAGE,
  UNAVAILABLE_MESSAGE,
} from './NearMeButton';

const originalGeo = Object.getOwnPropertyDescriptor(navigator, 'geolocation');
const originalPerms = Object.getOwnPropertyDescriptor(navigator, 'permissions');

const setNav = (key, value) => Object.defineProperty(navigator, key, { value, configurable: true });
const restoreNav = (key, original) => {
  if (original) Object.defineProperty(navigator, key, original);
  else delete navigator[key];
};

const geoWith = (impl) => ({ getCurrentPosition: vi.fn(impl) });
const button = () => screen.getByRole('button', { name: /show events near me/i });

describe('NearMeButton', () => {
  beforeEach(() => {
    mocks.map = { panTo: vi.fn(), setZoom: vi.fn() };
    setNav('permissions', undefined);
  });

  afterEach(() => {
    restoreNav('geolocation', originalGeo);
    restoreNav('permissions', originalPerms);
    mocks.map = null;
  });

  it('renders nothing without navigator.geolocation', () => {
    setNav('geolocation', undefined);
    const { container } = render(<NearMeButton />);
    expect(container).toBeEmptyDOMElement();
  });

  it('pans and zooms the map on success and passes the geolocation options', async () => {
    const geo = geoWith((ok) => ok({ coords: { latitude: -26.1, longitude: 28.2 } }));
    setNav('geolocation', geo);
    render(<NearMeButton />);
    await userEvent.click(button());
    expect(geo.getCurrentPosition.mock.calls[0][2]).toEqual(GEOLOCATION_OPTIONS);
    expect(mocks.map.panTo).toHaveBeenCalledWith({ lat: -26.1, lng: 28.2 });
    expect(mocks.map.setZoom).toHaveBeenCalledWith(NEAR_ME_ZOOM);
    expect(button()).toBeEnabled();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
  });

  it('does not throw on success when the map is not ready', async () => {
    mocks.map = null;
    setNav('geolocation', geoWith((ok) => ok({ coords: { latitude: 1, longitude: 2 } })));
    render(<NearMeButton />);
    await userEvent.click(button());
    expect(button()).toBeEnabled();
  });

  it('hides the button and explains when permission is denied', async () => {
    setNav('geolocation', geoWith((ok, fail) => fail({ code: 1 })));
    render(<NearMeButton />);
    await userEvent.click(button());
    expect(screen.getByRole('status')).toHaveTextContent(DENIED_MESSAGE);
    expect(screen.queryByRole('button', { name: /show events near me/i })).not.toBeInTheDocument();
    expect(mocks.map.panTo).not.toHaveBeenCalled();
  });

  it.each([
    ['timeout', 3],
    ['position unavailable', 2],
  ])('shows a dismissible message on %s and keeps the button', async (_name, code) => {
    setNav('geolocation', geoWith((ok, fail) => fail({ code })));
    render(<NearMeButton />);
    await userEvent.click(button());
    expect(screen.getByRole('status')).toHaveTextContent(UNAVAILABLE_MESSAGE);
    expect(button()).toBeEnabled();
    await userEvent.click(screen.getByRole('button', { name: /dismiss location message/i }));
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
  });

  it('shows a busy state while locating', async () => {
    let succeed;
    setNav('geolocation', geoWith((ok) => { succeed = ok; }));
    render(<NearMeButton />);
    await userEvent.click(button());
    expect(button()).toBeDisabled();
    expect(button()).toHaveTextContent('Locating');
    act(() => succeed({ coords: { latitude: 1, longitude: 2 } }));
    expect(button()).toBeEnabled();
  });

  it('is hidden up front when the Permissions API reports denied', async () => {
    setNav('geolocation', geoWith(() => {}));
    setNav('permissions', { query: vi.fn(() => Promise.resolve({ state: 'denied' })) });
    render(<NearMeButton />);
    await waitFor(() =>
      expect(screen.queryByRole('button', { name: /show events near me/i })).not.toBeInTheDocument()
    );
  });

  it('stays visible when the Permissions API reports prompt', async () => {
    const query = vi.fn(() => Promise.resolve({ state: 'prompt' }));
    setNav('geolocation', geoWith(() => {}));
    setNav('permissions', { query });
    render(<NearMeButton />);
    await waitFor(() => expect(query).toHaveBeenCalledWith({ name: 'geolocation' }));
    await act(async () => {});
    expect(button()).toBeInTheDocument();
  });

  it('ignores a throwing or rejecting Permissions API', async () => {
    setNav('geolocation', geoWith(() => {}));
    setNav('permissions', { query: () => { throw new Error('unsupported'); } });
    const { unmount } = render(<NearMeButton />);
    expect(button()).toBeInTheDocument();
    unmount();

    setNav('permissions', { query: () => Promise.reject(new Error('nope')) });
    render(<NearMeButton />);
    await act(async () => {});
    expect(button()).toBeInTheDocument();
  });
});
