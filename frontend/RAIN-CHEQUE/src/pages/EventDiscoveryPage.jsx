import React from 'react';
import { Link } from 'react-router-dom';
import { MapPin } from 'lucide-react';
import { APIProvider } from '@vis.gl/react-google-maps';
import { MapPlaceSearch } from '../components/discovery/PlaceSearch';
import defaultMapsConfig, { DEFAULT_BOUNDS_DEBOUNCE_MS } from '../config/mapsConfig';
import useDebouncedCallback from '../hooks/useDebouncedCallback';
import { sameBounds } from '../utils/boundsSpan';
import DiscoveryMap from '../components/discovery/DiscoveryMap';
import NearMeButton from '../components/discovery/NearMeButton';
import { EmptyState, ErrorPanel, LoadingBadge, ZoomInMessage } from '../components/discovery/DiscoveryOverlays';
import EventInfoCard from '../components/discovery/EventInfoCard';
import useDiscoverySnapshot from '../hooks/useDiscoverySnapshot';
import DiscoveryFilters from '../components/discovery/DiscoveryFilters';
import { eventService } from '../services/api';
import { EMPTY_FILTERS, describeFilters, isInvalidRange, toQueryFilters } from '../utils/discoveryFilters';
import defaultRealtimeConfig from '../config/realtimeConfig';
import useDiscoveryLiveUpdates from '../hooks/useDiscoveryLiveUpdates';
import LiveStatusIndicator from '../components/discovery/LiveStatusIndicator';
import { applyLiveUpdate, mergeSnapshotVersions } from '../utils/liveReconcile';

// `mapsConfig` and `realtimeConfig` are injectable so tests don't need to stub import.meta.env.
const EventDiscoveryPage = ({ mapsConfig = defaultMapsConfig, realtimeConfig = defaultRealtimeConfig, onBoundsChanged }) => {
  const { isMapsConfigured, maxBoundsSpanDegrees } = mapsConfig;
  // id -> highest version seen (snapshots and live messages, removals included).
  // Refreshed from every accepted snapshot response.
  const versionsRef = React.useRef(new Map());
  const { status, items, truncated, limit, error, requestSnapshot, applyToItems } = useDiscoverySnapshot({
    maxBoundsSpanDegrees,
    onSnapshot: (snapshotItems) => {
      versionsRef.current = mergeSnapshotVersions(versionsRef.current, snapshotItems);
    },
  });

  // The last bounds + filters actually sent; used to skip duplicate requests,
  // to detect the first load, and to match live updates against what is shown.
  const lastRequestedRef = React.useRef(null);

  // Live updates (read-only STOMP feed). Only connects when the map can be
  // shown; the map works from HTTP snapshots whatever the socket status is.
  // Updates are matched against the bounds + filters of the last request (what
  // the shown items reflect), not a pending debounced viewport.
  const handleLiveUpdate = (update) => {
    const last = lastRequestedRef.current;
    applyToItems((snapshot) => {
      const result = applyLiveUpdate(snapshot.items, update, {
        bounds: last?.bounds ?? null,
        filters: last?.query ?? {},
        versions: versionsRef.current,
        limit: snapshot.limit,
      });
      versionsRef.current = result.versions;
      if (import.meta.env.DEV) console.debug('[discovery] live update', result.reason, update);
      if (!result.changed && !result.truncated) return null;
      return { items: result.items, truncated: snapshot.truncated || result.truncated };
    });
  };
  // Messages sent while the socket was down are lost (the server keeps no
  // history), so a reconnect refetches the snapshot for the current viewport
  // and filters. The first connect does not: the first map idle already
  // requested one. The version map is kept: snapshot versions merge in with
  // the higher value winning, and server versions never decrease, so nothing
  // goes backwards. Resetting it would also drop the versions of removed
  // events, letting a late older upsert bring one back.
  // `reconnectRefreshed` drives a short "Map refreshed" note on the indicator.
  const [reconnectRefreshed, setReconnectRefreshed] = React.useState(false);
  const handleReconnect = () => {
    if (refetchCurrent()) setReconnectRefreshed(true);
  };
  const { status: liveStatus } = useDiscoveryLiveUpdates({
    enabled: Boolean(isMapsConfigured && realtimeConfig.enabled),
    url: realtimeConfig.url,
    reconnectDelayMs: realtimeConfig.reconnectDelayMs,
    maxReconnectDelayMs: realtimeConfig.maxReconnectDelayMs,
    heartbeatMs: realtimeConfig.heartbeatMs,
    onUpdate: handleLiveUpdate,
    onReconnect: handleReconnect,
  });

  // The note belongs to one connection; drop it when the socket goes down.
  React.useEffect(() => {
    if (liveStatus !== 'connected') setReconnectRefreshed(false);
  }, [liveStatus]);

  // The info-window task will render a card for the selected event.
  const [selectedId, setSelectedId] = React.useState(null);

  const selectedItem = React.useMemo(
    () => (selectedId == null ? null : items.find((i) => i.id === selectedId) || null),
    [items, selectedId]
  );

  // Drop the selection when its event leaves the result set.
  React.useEffect(() => {
    if (selectedId != null && !selectedItem) setSelectedId(null);
  }, [selectedId, selectedItem]);

  const closeCard = React.useCallback(() => setSelectedId(null), []);

  // Filter state lives here; refs hold the latest filters and bounds so the
  // map idle handler never reads a stale closure.
  const [filters, setFilters] = React.useState(EMPTY_FILTERS);
  const filtersRef = React.useRef(EMPTY_FILTERS);
  const boundsRef = React.useRef(null);

  const [categories, setCategories] = React.useState([]);
  const [categoriesLoading, setCategoriesLoading] = React.useState(false);
  const [categoriesError, setCategoriesError] = React.useState(false);

  // Fetch categories once on mount (only when the map can be shown).
  React.useEffect(() => {
    if (!isMapsConfigured) return undefined;
    let active = true;
    setCategoriesLoading(true);
    eventService
      .getCategories()
      .then((res) => {
        if (!active) return;
        setCategories(Array.isArray(res?.data) ? res.data : []);
        setCategoriesError(false);
      })
      .catch(() => {
        if (active) setCategoriesError(true);
      })
      .finally(() => {
        if (active) setCategoriesLoading(false);
      });
    return () => {
      active = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Sends a snapshot request without the duplicate check. Returns false when
  // nothing was sent (no bounds yet, or an invalid date range).
  const runSnapshot = (bounds, nextFilters) => {
    if (!bounds || isInvalidRange(nextFilters)) return false;
    const query = toQueryFilters(nextFilters);
    lastRequestedRef.current = { bounds, query, filtersKey: JSON.stringify(query) };
    requestSnapshot(bounds, query);
    return true;
  };

  // Debounced path: skip when bounds and filters match the last request.
  const requestIfChanged = (bounds) => {
    const last = lastRequestedRef.current;
    const filtersKey = JSON.stringify(toQueryFilters(filtersRef.current));
    if (last && last.filtersKey === filtersKey && sameBounds(last.bounds, bounds)) return;
    runSnapshot(bounds, filtersRef.current);
  };

  const { run: runDebounced, cancel: cancelDebounced } = useDebouncedCallback(
    requestIfChanged,
    mapsConfig.boundsDebounceMs ?? DEFAULT_BOUNDS_DEBOUNCE_MS
  );

  // onIdle can fire several times in quick succession (scroll-zoom, Places
  // fitBounds, clusterer re-renders), so bounds requests are debounced.
  // The FIRST idle is requested immediately (leading edge, once) so the
  // initial load isn't delayed; later idles wait for the map to settle.
  const handleBoundsChanged = (bounds) => {
    boundsRef.current = bounds;
    if (lastRequestedRef.current === null) {
      cancelDebounced();
      runSnapshot(bounds, filtersRef.current);
    } else {
      runDebounced(bounds);
    }
    if (onBoundsChanged) onBoundsChanged(bounds);
  };

  // Filter changes re-request immediately with the last known bounds and
  // drop any pending debounced bounds request (it would use stale filters).
  const applyFilters = (next) => {
    cancelDebounced();
    filtersRef.current = next;
    setFilters(next);
    runSnapshot(boundsRef.current, next);
  };

  const clearFilters = () => applyFilters(EMPTY_FILTERS);

  // Re-request with the last known bounds and the current filters.
  const retry = () => runSnapshot(boundsRef.current, filtersRef.current);

  // Forced refetch for a socket reconnect: same data source as a filter
  // change. It drops any pending debounced bounds request and bypasses the
  // duplicate-bounds skip (the bounds may be unchanged while the data is not).
  // boundsRef holds the latest viewport: the last requested bounds, or newer
  // ones whose debounced request is being cancelled here.
  const refetchCurrent = () => {
    cancelDebounced();
    return runSnapshot(boundsRef.current, filtersRef.current);
  };

  const invalidRange = isInvalidRange(filters);
  const filterLabel = describeFilters(filters);
  const countLabel = items.length === 1 ? '1 event in this area' : `${items.length} events in this area`;

  const showLoading = !invalidRange && status === 'loading';
  const showZoomIn = !invalidRange && status === 'zoomInRequired';
  const showError = !invalidRange && status === 'error';
  const showEmpty = !invalidRange && status === 'success' && items.length === 0;

  const showPlaceSearch = Boolean(isMapsConfigured && mapsConfig.placesEnabled);

  const content = (
    <div className="max-w-7xl mx-auto">
      {/* Header */}
      <div className="mb-8">
        <div className="border-4 border-black bg-black bg-mx-dots-red mx-dots-sm px-6 py-10 shadow-brutal-lg md:px-10 md:py-14">
          <h1 className="font-display uppercase tracking-tighter text-white text-4xl md:text-6xl">
            Event Discovery
          </h1>
          <p className="mt-4 max-w-2xl font-bold uppercase tracking-wide text-sm text-gray-200 md:text-base">
            Explore live events on the map near you
          </p>
        </div>
        <div className="mt-4 h-3 w-full bg-red-700 border-4 border-black"></div>
      </div>

      <div className="flex flex-col gap-6 lg:flex-row">
        {/* Filters area (populated by a later task) */}
        <aside
          aria-label="Event filters"
          data-testid="discovery-filters"
          className="border-4 border-black bg-white shadow-brutal p-6 lg:w-80 lg:shrink-0"
        >
          <h2 className="font-display uppercase tracking-tight text-lg">Filters</h2>
          {showPlaceSearch && (
            <div className="mt-4">
              <MapPlaceSearch />
            </div>
          )}
          {isMapsConfigured && (
            <div className="mt-4">
              <NearMeButton />
            </div>
          )}
          {isMapsConfigured && (
            <div className="mt-4">
              <DiscoveryFilters
                value={filters}
                onChange={applyFilters}
                onClear={clearFilters}
                categories={categories}
                categoriesLoading={categoriesLoading}
                categoriesError={categoriesError}
              />
            </div>
          )}
          <div data-testid="discovery-summary" aria-live="polite" className="mt-4 text-sm font-bold">
            {/* While the date range is invalid no request is sent; the inline error explains why. */}
            {!invalidRange && status === 'error' && (
              <p className="text-red-700">{error?.message || 'Could not load events.'}</p>
            )}
            {!invalidRange && status === 'success' && (
              <>
                <p>{filterLabel ? `${countLabel} · ${filterLabel}` : countLabel}</p>
                {truncated && <p className="mt-1 font-normal">Showing first {limit ?? items.length}, zoom in for more</p>}
              </>
            )}
          </div>
          {isMapsConfigured && (
            <div className="mt-3">
              <LiveStatusIndicator status={liveStatus} refreshed={reconnectRefreshed && status === 'success'} />
            </div>
          )}
        </aside>

        {/* Map area */}
        <section
          aria-label="Event map"
          className="relative flex-1 min-h-[60vh] lg:h-[70vh] border-4 border-black bg-white shadow-brutal"
        >
          {isMapsConfigured ? (
            <div
              data-testid="discovery-map-container"
              className="h-full min-h-[60vh] w-full"
            >
              <DiscoveryMap
                mapsConfig={mapsConfig}
                onBoundsChanged={handleBoundsChanged}
                items={items}
                selectedId={selectedId}
                onMarkerClick={(item) => setSelectedId(item.id)}
              />
              {showLoading && <LoadingBadge />}
              {showZoomIn && <ZoomInMessage />}
              {showEmpty && <EmptyState filtersActive={Boolean(filterLabel)} onClearFilters={clearFilters} />}
              {showError && <ErrorPanel error={error} onRetry={retry} />}
              {selectedItem && (
                <div className="absolute bottom-4 left-4 z-10 w-72 max-w-[calc(100%-2rem)]">
                  <EventInfoCard item={selectedItem} onClose={closeCard} />
                </div>
              )}
            </div>
          ) : (
            <div
              role="status"
              className="flex h-full min-h-[60vh] flex-col items-center justify-center gap-4 p-6 text-center"
            >
              <MapPin className="w-12 h-12 text-red-700" aria-hidden="true" />
              <p className="font-display uppercase tracking-tight text-lg">
                Map unavailable: Google Maps key not configured
              </p>
              <p className="max-w-md text-sm text-gray-700">
                Developers: set <code>VITE_GOOGLE_MAPS_API_KEY</code> in{' '}
                <code>frontend/RAIN-CHEQUE/.env</code> and restart the dev server.
              </p>
              <Link
                to="/events"
                className="inline-flex items-center justify-center border-4 border-black bg-red-700 px-5 py-2 font-display uppercase tracking-tight text-sm text-white shadow-brutal transition-transform duration-100 hover:-translate-x-[2px] hover:-translate-y-[2px] active:translate-x-[3px] active:translate-y-[3px] active:shadow-none"
              >
                Browse events list
              </Link>
            </div>
          )}
        </section>
      </div>
    </div>
  );

  // One APIProvider shared by the map and the sidebar Places search. Not
  // rendered at all without a key, so the no-key notice path loads nothing.
  return isMapsConfigured ? <APIProvider apiKey={mapsConfig.apiKey}>{content}</APIProvider> : content;
};

export default EventDiscoveryPage;
