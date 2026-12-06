import { useCallback, useEffect, useRef, useState } from 'react';
import { searchEventsInBounds, toDiscoveryError } from '../services/discoveryService';
import { exceedsMaxSpan } from '../utils/boundsSpan';

const INITIAL = { status: 'idle', items: [], truncated: false, limit: null, error: null };

// Statuses in which live updates may change the shown items.
const LIVE_STATUSES = ['success', 'loading'];

// Holds the map-viewport snapshot.
//   requestSnapshot(bounds, filters)  fetches a new snapshot (aborts the previous one)
//   applyToItems(fn)                  applies a live change to the shown items
//   onSnapshot(items, data)           option; called once per accepted response,
//                                     before the new items are set
//
// In-flight rule: a snapshot response always replaces the items when it lands,
// including any live changes applied while it was in flight. The response is
// newer server truth; the backend broadcasts only after commit, so a change
// committed before the query ran is already in it. A change committed while
// the query was running can be lost until the next refetch (documented in
// docs/discovery/frontend.md).
export default function useDiscoverySnapshot({ maxBoundsSpanDegrees = 5, onSnapshot } = {}) {
  const [state, setState] = useState(INITIAL);
  // Latest state, updated synchronously so several live updates in one tick
  // each see the previous one's result, and reducers run outside setState
  // (StrictMode may call updater functions twice).
  const stateRef = useRef(INITIAL);
  const controllerRef = useRef(null);
  const seqRef = useRef(0);
  const onSnapshotRef = useRef(onSnapshot);
  onSnapshotRef.current = onSnapshot;

  const commit = useCallback((next) => {
    stateRef.current = next;
    setState(next);
  }, []);

  const cancel = useCallback(() => {
    if (controllerRef.current) controllerRef.current.abort();
    controllerRef.current = null;
  }, []);

  const requestSnapshot = useCallback(
    async (bounds, filters = {}) => {
      cancel();
      const seq = ++seqRef.current;

      if (!bounds) return;
      if (exceedsMaxSpan(bounds, maxBoundsSpanDegrees)) {
        commit({ ...INITIAL, status: 'zoomInRequired' });
        return;
      }

      const controller = new AbortController();
      controllerRef.current = controller;
      // Keep previous items visible while reloading.
      commit({ ...stateRef.current, status: 'loading', error: null });

      try {
        const data = await searchEventsInBounds({ ...bounds, ...filters }, { signal: controller.signal });
        if (seq !== seqRef.current) return;
        const items = Array.isArray(data?.items) ? data.items : [];
        if (onSnapshotRef.current) onSnapshotRef.current(items, data);
        commit({
          status: 'success',
          items,
          truncated: Boolean(data?.truncated),
          limit: data?.limit ?? null,
          error: null,
        });
      } catch (err) {
        if (seq !== seqRef.current) return;
        const mapped = toDiscoveryError(err);
        if (mapped.kind === 'aborted') return;
        commit({ ...stateRef.current, status: 'error', error: mapped });
      }
    },
    [cancel, commit, maxBoundsSpanDegrees]
  );

  // fn({ items, truncated, limit, status }) returns { items?, truncated? } or
  // null for no change. Ignored unless a snapshot is shown or loading. Returns
  // true when the state changed. Returning the same items array and truncated
  // value causes no re-render.
  const applyToItems = useCallback(
    (fn) => {
      const prev = stateRef.current;
      if (!LIVE_STATUSES.includes(prev.status)) return false;
      const patch = fn({ items: prev.items, truncated: prev.truncated, limit: prev.limit, status: prev.status });
      if (!patch) return false;
      const items = Array.isArray(patch.items) ? patch.items : prev.items;
      const truncated = typeof patch.truncated === 'boolean' ? patch.truncated : prev.truncated;
      if (items === prev.items && truncated === prev.truncated) return false;
      commit({ ...prev, items, truncated });
      return true;
    },
    [commit]
  );

  useEffect(() => cancel, [cancel]);

  return { ...state, requestSnapshot, applyToItems };
}
