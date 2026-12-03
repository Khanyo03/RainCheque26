import { useCallback, useEffect, useRef, useState } from 'react';
import { searchEventsInBounds, toDiscoveryError } from '../services/discoveryService';
import { exceedsMaxSpan } from '../utils/boundsSpan';

const INITIAL = { status: 'idle', items: [], truncated: false, limit: null, error: null };

// Holds the map-viewport snapshot. requestSnapshot is called directly for now;
// a later task can wrap it in a debounce without changing this hook.
export default function useDiscoverySnapshot({ maxBoundsSpanDegrees = 5 } = {}) {
  const [state, setState] = useState(INITIAL);
  const controllerRef = useRef(null);
  const seqRef = useRef(0);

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
        setState({ ...INITIAL, status: 'zoomInRequired' });
        return;
      }

      const controller = new AbortController();
      controllerRef.current = controller;
      // Keep previous items visible while reloading.
      setState((prev) => ({ ...prev, status: 'loading', error: null }));

      try {
        const data = await searchEventsInBounds({ ...bounds, ...filters }, { signal: controller.signal });
        if (seq !== seqRef.current) return;
        setState({
          status: 'success',
          items: Array.isArray(data?.items) ? data.items : [],
          truncated: Boolean(data?.truncated),
          limit: data?.limit ?? null,
          error: null,
        });
      } catch (err) {
        if (seq !== seqRef.current) return;
        const mapped = toDiscoveryError(err);
        if (mapped.kind === 'aborted') return;
        setState((prev) => ({ ...prev, status: 'error', error: mapped }));
      }
    },
    [cancel, maxBoundsSpanDegrees]
  );

  useEffect(() => cancel, [cancel]);

  return { ...state, requestSnapshot };
}
