import React from 'react';

// Small socket status line for the discovery sidebar.
//   connected               -> "Live"
//   disconnected / error    -> "Live updates paused" (the map keeps working over HTTP)
//   disabled / connecting   -> nothing
// refreshed: while connected, adds "Reconnected. Map refreshed." (set by the
// page once the reconnect snapshot has loaded). The polite live region
// announces it.
const LiveStatusIndicator = ({ status, refreshed = false }) => {
  const live = status === 'connected';
  const paused = status === 'disconnected' || status === 'error';
  if (!live && !paused) return null;

  return (
    <div
      role="status"
      aria-live="polite"
      data-testid="discovery-live-status"
      className="flex items-start gap-2 text-xs font-bold uppercase tracking-wide"
    >
      <span
        aria-hidden="true"
        className={`mt-1 inline-block h-2 w-2 shrink-0 border border-black ${live ? 'bg-green-600' : 'bg-gray-400'}`}
      />
      <span>
        {live ? 'Live' : 'Live updates paused'}
        {live && refreshed && (
          <span className="block font-normal normal-case tracking-normal text-gray-700">
            Reconnected. Map refreshed.
          </span>
        )}
        {paused && (
          <span className="block font-normal normal-case tracking-normal text-gray-700">
            Reconnecting. Moving the map still refreshes events.
          </span>
        )}
      </span>
    </div>
  );
};

export default LiveStatusIndicator;
