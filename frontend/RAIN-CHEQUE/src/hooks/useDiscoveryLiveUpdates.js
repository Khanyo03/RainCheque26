import { useEffect, useRef, useState } from 'react';
import { createRealtimeClient, REALTIME_STATUS } from '../services/realtimeClient';

// Connects to the public discovery feed while mounted and enabled.
//   onUpdate(update)  called for each valid message; always the LATEST callback
//   onReconnect()     called when a connection is re-established after an
//                     earlier one in the same session (not on the first
//                     connect). Messages sent while disconnected are lost, so
//                     the caller should refetch its snapshot here.
// Returns { status }: 'disabled' | 'connecting' | 'connected' | 'disconnected' | 'error'.
// With enabled=false or no url nothing is created and status is 'disabled'.
export default function useDiscoveryLiveUpdates({
  enabled,
  url,
  onUpdate,
  onReconnect,
  reconnectDelayMs,
  maxReconnectDelayMs,
  heartbeatMs,
}) {
  const active = Boolean(enabled && url);
  const [status, setStatus] = useState(active ? REALTIME_STATUS.CONNECTING : REALTIME_STATUS.DISABLED);

  // Updated on every render so socket callbacks never call a stale closure.
  const onUpdateRef = useRef(onUpdate);
  const onReconnectRef = useRef(onReconnect);
  onUpdateRef.current = onUpdate;
  onReconnectRef.current = onReconnect;

  useEffect(() => {
    if (!active) return undefined;
    let mounted = true;
    let connectedBefore = false;
    const client = createRealtimeClient({
      url,
      reconnectDelayMs,
      maxReconnectDelayMs,
      heartbeatMs,
      onUpdate: (update) => {
        if (mounted && onUpdateRef.current) onUpdateRef.current(update);
      },
      onStatusChange: (next) => {
        if (!mounted) return;
        setStatus(next);
        if (next !== REALTIME_STATUS.CONNECTED) return;
        if (connectedBefore && onReconnectRef.current) onReconnectRef.current();
        connectedBefore = true;
      },
    });
    client.start();
    return () => {
      mounted = false;
      client.stop();
    };
  }, [active, url, reconnectDelayMs, maxReconnectDelayMs, heartbeatMs]);

  return { status: active ? status : REALTIME_STATUS.DISABLED };
}
