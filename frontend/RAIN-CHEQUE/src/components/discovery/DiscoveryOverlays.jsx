import React from 'react';
import { AlertTriangle, Loader2, MapPin, ZoomIn } from 'lucide-react';

const BOX = 'pointer-events-auto border-4 border-black bg-white shadow-brutal p-4 text-center';
const BUTTON =
  'mt-3 inline-flex items-center justify-center border-4 border-black bg-red-700 px-4 py-1 font-display uppercase tracking-tight text-sm text-white shadow-brutal';

export const ERROR_MESSAGES = {
  network: "Can't reach the server",
  server: 'Something went wrong loading events',
};

export function errorText(error) {
  if (!error) return ERROR_MESSAGES.server;
  if (error.kind === 'network') return ERROR_MESSAGES.network;
  if (error.kind === 'validation') return error.message || 'Invalid request';
  return ERROR_MESSAGES.server;
}

// Non-blocking indicator; markers stay visible and interactive underneath.
export const LoadingBadge = () => (
  <div
    role="status"
    aria-live="polite"
    className="pointer-events-none absolute right-4 top-4 z-10 flex items-center gap-2 border-4 border-black bg-white px-3 py-1 text-sm font-bold shadow-brutal"
  >
    <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
    <span>Loading events…</span>
  </div>
);

// The wrapper ignores pointer events so the map stays draggable around the box.
const CenterOverlay = ({ children }) => (
  <div className="pointer-events-none absolute inset-x-0 top-4 z-10 flex justify-center px-4">{children}</div>
);

export const EmptyState = ({ filtersActive, onClearFilters }) => (
  <CenterOverlay>
    <div role="status" aria-live="polite" className={BOX} data-testid="discovery-empty-state">
      <MapPin className="mx-auto h-6 w-6 text-red-700" aria-hidden="true" />
      <p className="font-display uppercase tracking-tight">
        {filtersActive ? 'No events match your filters in this area' : 'No events in this area'}
      </p>
      {filtersActive ? (
        <button type="button" onClick={onClearFilters} className={BUTTON}>
          Clear filters
        </button>
      ) : (
        <p className="mt-1 text-sm">Try zooming out or moving the map</p>
      )}
    </div>
  </CenterOverlay>
);

export const ZoomInMessage = () => (
  <CenterOverlay>
    <div role="status" aria-live="polite" className={BOX}>
      <ZoomIn className="mx-auto h-6 w-6 text-red-700" aria-hidden="true" />
      <p className="font-display uppercase tracking-tight">Zoom in to see events</p>
    </div>
  </CenterOverlay>
);

export const ErrorPanel = ({ error, onRetry }) => (
  <CenterOverlay>
    <div role="alert" className={BOX}>
      <AlertTriangle className="mx-auto h-6 w-6 text-red-700" aria-hidden="true" />
      <p className="font-display uppercase tracking-tight">{errorText(error)}</p>
      <button type="button" onClick={onRetry} className={BUTTON}>
        Retry
      </button>
    </div>
  </CenterOverlay>
);
