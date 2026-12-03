import React from 'react';
import { useMap } from '@vis.gl/react-google-maps';
import { DISCOVERY_MAP_ID } from './DiscoveryMap';

export const NEAR_ME_ZOOM = 13;
export const GEOLOCATION_OPTIONS = { enableHighAccuracy: false, timeout: 10000, maximumAge: 60000 };
export const DENIED_MESSAGE = 'Location permission denied. Showing the default area.';
export const UNAVAILABLE_MESSAGE = "Couldn't get your location.";

const hasGeolocation = () => typeof navigator !== 'undefined' && Boolean(navigator.geolocation);

// Inner component so useMap is only called when the button can render.
const NearMe = () => {
  const map = useMap(DISCOVERY_MAP_ID);
  const [denied, setDenied] = React.useState(false);
  const [busy, setBusy] = React.useState(false);
  const [note, setNote] = React.useState(null);
  const mounted = React.useRef(true);

  React.useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  // Optional: pre-hide when permission is already denied. Never prompts.
  React.useEffect(() => {
    try {
      const result = navigator.permissions?.query?.({ name: 'geolocation' });
      if (result && typeof result.then === 'function') {
        result
          .then((s) => {
            if (!mounted.current || !s) return;
            if (s.state === 'denied') setDenied(true);
          })
          .catch(() => {});
      }
    } catch {
      // Permissions API unsupported; ignore.
    }
  }, []);

  const handleClick = () => {
    setNote(null);
    setBusy(true);
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        if (!mounted.current) return;
        setBusy(false);
        const location = { lat: pos.coords.latitude, lng: pos.coords.longitude };
        // The map's idle event then drives the normal debounced snapshot.
        if (map) {
          map.panTo(location);
          map.setZoom(NEAR_ME_ZOOM);
        }
      },
      (err) => {
        if (!mounted.current) return;
        setBusy(false);
        if (err?.code === 1) {
          setDenied(true);
          setNote(DENIED_MESSAGE);
        } else {
          setNote(UNAVAILABLE_MESSAGE);
        }
      },
      GEOLOCATION_OPTIONS
    );
  };

  return (
    <div data-testid="near-me">
      {!denied && (
        <button
          type="button"
          onClick={handleClick}
          disabled={busy}
          aria-label="Show events near me"
          className="w-full border-4 border-black bg-white px-3 py-2 font-display uppercase tracking-tight text-sm shadow-brutal disabled:opacity-60"
        >
          {busy ? 'Locating…' : 'Near me'}
        </button>
      )}
      {note && (
        <div role="status" aria-live="polite" className="mt-2 flex items-start justify-between gap-2 border-4 border-black bg-yellow-100 p-2 text-sm">
          <span>{note}</span>
          <button type="button" onClick={() => setNote(null)} aria-label="Dismiss location message" className="font-bold">
            ×
          </button>
        </div>
      )}
    </div>
  );
};

// Must render inside <APIProvider>. Renders nothing without geolocation.
const NearMeButton = () => (hasGeolocation() ? <NearMe /> : null);

export default NearMeButton;
