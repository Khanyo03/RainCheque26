import React from 'react';
import { useMap, useMapsLibrary } from '@vis.gl/react-google-maps';
import { boundsToObject, DISCOVERY_MAP_ID } from './DiscoveryMap';

// Places search using the NEW Places API: google.maps.places.PlaceAutocompleteElement
// (<gmp-place-autocomplete>) loaded via useMapsLibrary('places'). The legacy
// google.maps.places.Autocomplete widget is not available to new customers.
// Requires "Places API (New)" to be enabled on the Google Cloud project and
// allowed in the key's API restrictions.

export const PLACE_SEARCH_LABEL = 'Search location';
// Restrict suggestions to South Africa. Change here (or make it a prop/env
// value later) to widen the search.
export const DEFAULT_REGION_CODES = ['za'];
// Zoom used when a place has no viewport, only a point.
export const POINT_ZOOM = 14;

// LatLng (functions) or LatLngLiteral (numbers) -> { lat, lng } plain numbers.
export function locationToObject(location) {
  if (!location) return null;
  const lat = Number(typeof location.lat === 'function' ? location.lat() : location.lat);
  const lng = Number(typeof location.lng === 'function' ? location.lng() : location.lng);
  if (!Number.isFinite(lat) || !Number.isFinite(lng)) return null;
  return { lat, lng };
}

// LatLngBounds (functions) or LatLngBoundsLiteral (numbers) -> plain numbers.
export function viewportToObject(viewport) {
  if (!viewport) return null;
  if (typeof viewport.getNorthEast === 'function') return boundsToObject(viewport);
  const { north, south, east, west } = viewport;
  const out = { north: Number(north), south: Number(south), east: Number(east), west: Number(west) };
  return Object.values(out).every(Number.isFinite) ? out : null;
}

// Place -> { viewport?, location? } with plain numbers. Null when neither exists.
export function placeToTarget(place) {
  const viewport = viewportToObject(place?.viewport);
  const location = locationToObject(place?.location);
  if (!viewport && !location) return null;
  const target = {};
  if (viewport) target.viewport = viewport;
  if (location) target.location = location;
  return target;
}

// Handles the element's 'gmp-select' event: resolve the prediction to a Place,
// fetch only the fields we need, and report a plain-number target.
export async function handlePlaceSelect(event, onPlaceSelected) {
  const place = event?.placePrediction?.toPlace?.();
  if (!place) return;
  await place.fetchFields({ fields: ['location', 'viewport'] });
  const target = placeToTarget(place);
  if (target && onPlaceSelected) onPlaceSelected(target);
}

// Moves an uncontrolled map. The map's idle event then drives the normal
// bounds -> snapshot fetch, so no separate request is made here.
export function moveMapToPlace(map, target) {
  if (!map || !target) return;
  if (target.viewport) {
    map.fitBounds(target.viewport);
  } else if (target.location) {
    map.panTo(target.location);
    map.setZoom(POINT_ZOOM);
  }
}

// Must render inside <APIProvider>.
const PlaceSearch = ({ onPlaceSelected, regionCodes = DEFAULT_REGION_CODES }) => {
  const placesLib = useMapsLibrary('places');
  const hostRef = React.useRef(null);
  const callbackRef = React.useRef(onPlaceSelected);
  callbackRef.current = onPlaceSelected;

  React.useEffect(() => {
    if (!placesLib || !hostRef.current) return undefined;
    const host = hostRef.current;
    const element = new placesLib.PlaceAutocompleteElement({ includedRegionCodes: regionCodes });
    element.setAttribute('aria-label', PLACE_SEARCH_LABEL);
    const listener = (event) => {
      handlePlaceSelect(event, (target) => callbackRef.current?.(target)).catch(() => {});
    };
    element.addEventListener('gmp-select', listener);
    host.appendChild(element);
    return () => {
      element.removeEventListener('gmp-select', listener);
      element.remove();
    };
  }, [placesLib, regionCodes]);

  return (
    <div role="search" aria-label={PLACE_SEARCH_LABEL} data-testid="place-search">
      <p className="mb-2 font-display uppercase tracking-tight text-sm">{PLACE_SEARCH_LABEL}</p>
      {/* Disabled placeholder until the Places library has loaded. */}
      {!placesLib && (
        <input
          type="text"
          disabled
          aria-label={PLACE_SEARCH_LABEL}
          placeholder="Loading search..."
          className="w-full border-4 border-black bg-gray-100 px-3 py-2 text-sm"
        />
      )}
      <div ref={hostRef} />
    </div>
  );
};

// Connects PlaceSearch to the discovery map. Must render inside <APIProvider>.
export const MapPlaceSearch = (props) => {
  const map = useMap(DISCOVERY_MAP_ID);
  return <PlaceSearch {...props} onPlaceSelected={(target) => moveMapToPlace(map, target)} />;
};

export default PlaceSearch;
