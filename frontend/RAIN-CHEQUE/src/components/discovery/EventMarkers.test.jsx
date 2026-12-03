import React from 'react';
import { render, screen, fireEvent } from '@testing-library/react';
import { vi } from 'vitest';

const mocks = vi.hoisted(() => ({
  map: { fake: 'map' },
  clusterers: [],
  pins: [],
}));

vi.mock('@vis.gl/react-google-maps', async () => {
  const React = await import('react');
  return {
    useMap: () => mocks.map,
    AdvancedMarker: React.forwardRef(({ title, onClick, children, position }, ref) => (
      <button
        type="button"
        ref={ref}
        title={title}
        data-testid="marker"
        data-position={JSON.stringify(position)}
        onClick={onClick}
      >
        {children}
      </button>
    )),
    Pin: (props) => {
      mocks.pins.push(props);
      return <span data-testid="pin" data-background={props.background} />;
    },
  };
});

vi.mock('@googlemaps/markerclusterer', () => ({
  MarkerClusterer: class {
    constructor(options) {
      this.options = options;
      this.markers = [];
      this.calls = [];
      mocks.clusterers.push(this);
    }
    addMarkers(markers) {
      this.calls.push('addMarkers');
      this.markers.push(...markers);
    }
    clearMarkers() {
      this.calls.push('clearMarkers');
      this.markers = [];
    }
    setMap(map) {
      this.calls.push('setMap');
      this.map = map;
    }
  },
}));

import EventMarkers, { getMappableItems, hasValidCoordinates, PIN_COLORS } from './EventMarkers';

const item = (id, extra = {}) => ({ id, title: `Event ${id}`, latitude: -26.2, longitude: 28.04, ...extra });

describe('getMappableItems', () => {
  it('keeps only items with finite coordinates', () => {
    const items = [
      item(1),
      item(2, { latitude: null }),
      item(3, { longitude: undefined }),
      item(4, { latitude: 'abc' }),
      item(5, { latitude: Infinity }),
      item(6, { latitude: 0, longitude: 0 }),
    ];
    expect(getMappableItems(items).map((i) => i.id)).toEqual([1, 6]);
    expect(getMappableItems(undefined)).toEqual([]);
    expect(hasValidCoordinates(null)).toBe(false);
  });
});

describe('EventMarkers', () => {
  beforeEach(() => {
    mocks.clusterers.length = 0;
    mocks.pins.length = 0;
  });

  it('renders one marker per valid item and skips the rest', () => {
    render(<EventMarkers items={[item(1), item(2, { latitude: null }), item(3)]} />);
    const markers = screen.getAllByTestId('marker');
    expect(markers).toHaveLength(2);
    expect(screen.getByTitle('Event 1')).toBeInTheDocument();
    expect(screen.queryByTitle('Event 2')).not.toBeInTheDocument();
  });

  it('calls onMarkerClick with the item', () => {
    const onMarkerClick = vi.fn();
    const items = [item(1), item(3)];
    render(<EventMarkers items={items} onMarkerClick={onMarkerClick} />);
    fireEvent.click(screen.getByTitle('Event 3'));
    expect(onMarkerClick).toHaveBeenCalledWith(items[1]);
  });

  it('creates the clusterer once with the map and registers markers', () => {
    const { rerender } = render(<EventMarkers items={[item(1), item(2)]} />);
    expect(mocks.clusterers).toHaveLength(1);
    expect(mocks.clusterers[0].options).toEqual({ map: mocks.map });
    expect(mocks.clusterers[0].markers).toHaveLength(2);
    rerender(<EventMarkers items={[item(1), item(2), item(3)]} />);
    expect(mocks.clusterers).toHaveLength(1);
    expect(mocks.clusterers[0].markers).toHaveLength(3);
  });

  it('removes a marker from the map and clusterer when its item is removed', () => {
    const { rerender } = render(<EventMarkers items={[item(1), item(2)]} />);
    rerender(<EventMarkers items={[item(2)]} />);
    expect(screen.queryByTitle('Event 1')).not.toBeInTheDocument();
    const clusterer = mocks.clusterers[0];
    expect(clusterer.markers).toHaveLength(1);
    expect(clusterer.markers[0].title).toBe('Event 2');
  });

  it('moves an existing marker when its coordinates change without duplicating it', () => {
    const { rerender } = render(<EventMarkers items={[item(1), item(2)]} />);
    const clusterer = mocks.clusterers[0];
    const before = clusterer.markers.find((m) => m.title === 'Event 1');

    rerender(<EventMarkers items={[item(1, { latitude: -25.5, longitude: 28.5 }), item(2)]} />);

    expect(screen.getAllByTestId('marker')).toHaveLength(2);
    expect(screen.getAllByTitle('Event 1')).toHaveLength(1);
    expect(JSON.parse(screen.getByTitle('Event 1').dataset.position)).toEqual({ lat: -25.5, lng: 28.5 });
    expect(mocks.clusterers).toHaveLength(1);
    expect(clusterer.markers).toHaveLength(2);
    // Same keyed element is reused, not remounted.
    expect(clusterer.markers.find((m) => m.title === 'Event 1')).toBe(before);
  });

  it('clears the clusterer and detaches it from the map on unmount', () => {
    const { unmount } = render(<EventMarkers items={[item(1)]} />);
    const clusterer = mocks.clusterers[0];
    unmount();
    expect(clusterer.calls.slice(-2)).toEqual(['clearMarkers', 'setMap']);
    expect(clusterer.map).toBeNull();
    expect(clusterer.markers).toHaveLength(0);
  });

  it('highlights the selected pin', () => {
    render(<EventMarkers items={[item(1), item(2)]} selectedId={2} />);
    const pins = screen.getAllByTestId('pin');
    expect(pins[0]).toHaveAttribute('data-background', PIN_COLORS.normal.background);
    expect(pins[1]).toHaveAttribute('data-background', PIN_COLORS.selected.background);
  });
});
