import React from 'react';
import { Link } from 'react-router-dom';
import { AlertTriangle } from 'lucide-react';
import { Map, useApiLoadingStatus } from '@vis.gl/react-google-maps';
import EventMarkers from './EventMarkers';

// Convert a google.maps.LatLngBounds (or any object exposing getNorthEast() /
// getSouthWest()) into plain numbers. Returns null when bounds are unavailable.
export function boundsToObject(bounds) {
  if (!bounds || typeof bounds.getNorthEast !== 'function' || typeof bounds.getSouthWest !== 'function') {
    return null;
  }
  const ne = bounds.getNorthEast();
  const sw = bounds.getSouthWest();
  return {
    north: Number(ne.lat()),
    south: Number(sw.lat()),
    east: Number(ne.lng()),
    west: Number(sw.lng()),
  };
}

// Load failures that APIProvider reports through its status:
//  - FAILED: the script could not be loaded (network, blocked, bad URL).
//  - AUTH_FAILURE: Google called gm_authFailure (invalid key, billing, restrictions).
// LIMITATION: a referrer-restricted or otherwise rejected key frequently loads
// the script fine and only paints Google's own error overlay inside the map
// canvas. Not every such case reaches AUTH_FAILURE, so this state cannot catch
// all bad-key situations.
const FAILED_STATUSES = ['FAILED', 'AUTH_FAILURE'];

export const DISCOVERY_MAP_ID = 'discovery-map';

export const MAP_ERROR_MESSAGE = 'Map failed to load. Check the Google Maps key restrictions.';

const MapLoadError = () => (
  <div
    role="alert"
    className="flex h-full min-h-[60vh] flex-col items-center justify-center gap-4 p-6 text-center"
  >
    <AlertTriangle className="w-12 h-12 text-red-700" aria-hidden="true" />
    <p className="font-display uppercase tracking-tight text-lg">{MAP_ERROR_MESSAGE}</p>
    <Link
      to="/events"
      className="inline-flex items-center justify-center border-4 border-black bg-red-700 px-5 py-2 font-display uppercase tracking-tight text-sm text-white shadow-brutal transition-transform duration-100 hover:-translate-x-[2px] hover:-translate-y-[2px] active:translate-x-[3px] active:translate-y-[3px] active:shadow-none"
    >
      Browse events list
    </Link>
  </div>
);

// Must render inside <APIProvider> to read the loading status.
const MapOrError = ({ mapsConfig, onBoundsChanged, items, onMarkerClick, selectedId, children }) => {
  const status = useApiLoadingStatus();
  if (FAILED_STATUSES.includes(status)) return <MapLoadError />;

  const handleIdle = (event) => {
    if (!onBoundsChanged) return;
    const bounds = boundsToObject(event?.map?.getBounds?.());
    if (bounds) onBoundsChanged(bounds);
  };

  return (
    <Map
      // Registered by id so components outside <Map> (Places search) can get
      // the instance with useMap(DISCOVERY_MAP_ID).
      id={DISCOVERY_MAP_ID}
      // Uncontrolled: the user owns the camera after first render.
      defaultCenter={mapsConfig.defaultCenter}
      defaultZoom={mapsConfig.defaultZoom}
      mapId={mapsConfig.mapId}
      // Cooperative: one-finger drags / plain wheel scroll the page; the map
      // needs two fingers or ctrl+wheel. Avoids trapping mobile scrolling.
      gestureHandling="cooperative"
      // Keep zoom controls; hide street view, map type and fullscreen clutter.
      zoomControl={true}
      streetViewControl={false}
      mapTypeControl={false}
      fullscreenControl={false}
      // onIdle fires once the map stops moving (pan/zoom finished).
      onIdle={handleIdle}
      style={{ width: '100%', height: '100%' }}
    >
      {items && <EventMarkers items={items} onMarkerClick={onMarkerClick} selectedId={selectedId} />}
      {children}
    </Map>
  );
};

// <APIProvider> is NOT rendered here. EventDiscoveryPage owns it so the map and
// the sidebar Places search share one Maps API loader. This component must be
// rendered inside an <APIProvider>.
const DiscoveryMap = MapOrError;

export default DiscoveryMap;
