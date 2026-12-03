import React, { useCallback, useEffect, useRef, useState } from 'react';
import { AdvancedMarker, Pin, useMap } from '@vis.gl/react-google-maps';
import { MarkerClusterer } from '@googlemaps/markerclusterer';

// Brand colours (tailwind red scale).
export const PIN_COLORS = {
  normal: { background: '#b91c1c', borderColor: '#000000', glyphColor: '#ffffff' },
  selected: { background: '#000000', borderColor: '#b91c1c', glyphColor: '#ffffff' },
};

// Only items with finite numeric coordinates can be placed on the map.
export function hasValidCoordinates(item) {
  if (!item) return false;
  const { latitude, longitude } = item;
  if (latitude === null || latitude === undefined || longitude === null || longitude === undefined) return false;
  if (latitude === '' || longitude === '') return false;
  return Number.isFinite(Number(latitude)) && Number.isFinite(Number(longitude));
}

export function getMappableItems(items) {
  return Array.isArray(items) ? items.filter(hasValidCoordinates) : [];
}

// Clustering follows the vis.gl marker-clustering example: one MarkerClusterer
// per map, markers registered through a ref callback, and the clusterer
// re-synced whenever the set of live markers changes.
const EventMarkers = ({ items, onMarkerClick, selectedId }) => {
  const map = useMap();
  const clustererRef = useRef(null);
  const [markers, setMarkers] = useState({});

  // Create once per map; clean up on unmount or map change.
  useEffect(() => {
    if (!map) return undefined;
    const clusterer = new MarkerClusterer({ map });
    clustererRef.current = clusterer;
    return () => {
      clusterer.clearMarkers();
      clusterer.setMap(null);
      clustererRef.current = null;
    };
  }, [map]);

  // Re-sync when markers are added or removed (removed ids drop out of `markers`).
  useEffect(() => {
    const clusterer = clustererRef.current;
    if (!clusterer) return;
    clusterer.clearMarkers();
    clusterer.addMarkers(Object.values(markers));
  }, [markers, map]);

  const setMarkerRef = useCallback((marker, id) => {
    setMarkers((prev) => {
      if (marker) {
        if (prev[id] === marker) return prev;
        return { ...prev, [id]: marker };
      }
      if (!(id in prev)) return prev;
      const next = { ...prev };
      delete next[id];
      return next;
    });
  }, []);

  // Stable ref callback per id: an inline arrow would change every render,
  // making React call it with null then the marker each time (render loop).
  const refCallbacks = useRef(new Map());
  const getRefCallback = (id) => {
    if (!refCallbacks.current.has(id)) {
      refCallbacks.current.set(id, (marker) => setMarkerRef(marker, id));
    }
    return refCallbacks.current.get(id);
  };

  return (
    <>
      {getMappableItems(items).map((item) => {
        const colors = item.id === selectedId ? PIN_COLORS.selected : PIN_COLORS.normal;
        return (
          <AdvancedMarker
            key={item.id}
            position={{ lat: Number(item.latitude), lng: Number(item.longitude) }}
            title={item.title}
            onClick={() => onMarkerClick && onMarkerClick(item)}
            ref={getRefCallback(item.id)}
          >
            <Pin {...colors} scale={item.id === selectedId ? 1.3 : 1} />
          </AdvancedMarker>
        );
      })}
    </>
  );
};

export default EventMarkers;
