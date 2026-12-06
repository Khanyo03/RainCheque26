import { Client, ReconnectionTimeMode } from '@stomp/stompjs';
import {
  DEFAULT_HEARTBEAT_MS,
  DEFAULT_MAX_RECONNECT_DELAY_MS,
  DEFAULT_RECONNECT_DELAY_MS,
  DISCOVERY_TOPIC,
} from '../config/realtimeConfig';

// Thin, read-only wrapper around @stomp/stompjs for the public discovery feed.
// Contract: docs/discovery/realtime-contract.md. The socket is only a hint;
// the REST snapshot stays the source of truth.

export const REALTIME_STATUS = Object.freeze({
  DISABLED: 'disabled',
  CONNECTING: 'connecting',
  CONNECTED: 'connected',
  DISCONNECTED: 'disconnected',
  ERROR: 'error',
});

export const UPDATE_TYPES = Object.freeze({ UPSERTED: 'EVENT_UPSERTED', REMOVED: 'EVENT_REMOVED' });

const isFiniteNumber = (v) => typeof v === 'number' && Number.isFinite(v);

// Parses one message body. Returns a normalised update, or null when the body
// is not JSON or does not match the contract (unknown type, missing id/version,
// upsert without a summary). Never throws.
export function parseDiscoveryUpdate(body) {
  let data;
  try {
    data = JSON.parse(body);
  } catch {
    return null;
  }
  if (!data || typeof data !== 'object' || Array.isArray(data)) return null;
  const { type, eventId, version, occurredAt, summary } = data;
  if (type !== UPDATE_TYPES.UPSERTED && type !== UPDATE_TYPES.REMOVED) return null;
  if (!isFiniteNumber(eventId) || !isFiniteNumber(version)) return null;
  const isUpsert = type === UPDATE_TYPES.UPSERTED;
  if (isUpsert && (!summary || typeof summary !== 'object' || Array.isArray(summary))) return null;
  return {
    type,
    eventId,
    version,
    occurredAt: typeof occurredAt === 'string' ? occurredAt : null,
    summary: isUpsert ? summary : null,
  };
}

const noop = () => {};

// createRealtimeClient({ url, onUpdate, onStatusChange, reconnectDelayMs, maxReconnectDelayMs, heartbeatMs })
//   -> { start, stop }
// Status: 'connecting' on start, 'connected' after the STOMP CONNECTED frame,
// 'disconnected' when the socket closes, 'error' on a socket error or STOMP
// ERROR frame (kept until the next successful connect). stompjs reconnects on
// its own with exponential backoff (reconnectDelayMs doubling up to
// maxReconnectDelayMs). Nothing is reported after stop().
// The client never publishes: the endpoint is read-only and rejects SEND.
export function createRealtimeClient({
  url,
  onUpdate = noop,
  onStatusChange = noop,
  reconnectDelayMs = DEFAULT_RECONNECT_DELAY_MS,
  maxReconnectDelayMs = DEFAULT_MAX_RECONNECT_DELAY_MS,
  heartbeatMs = DEFAULT_HEARTBEAT_MS,
  topic = DISCOVERY_TOPIC,
} = {}) {
  let client = null;
  let stopped = false;
  let status = null;

  const setStatus = (next) => {
    if (stopped || next === status) return;
    status = next;
    onStatusChange(next);
  };

  const handleMessage = (message) => {
    const update = parseDiscoveryUpdate(message?.body);
    if (!update) {
      console.warn('[realtime] ignored malformed discovery message');
      return;
    }
    try {
      onUpdate(update);
    } catch (err) {
      // A consumer bug must not break the STOMP connection.
      console.error('[realtime] discovery update handler failed', err);
    }
  };

  const start = () => {
    if (client || stopped) return;
    client = new Client({
      brokerURL: url,
      reconnectDelay: reconnectDelayMs,
      maxReconnectDelay: maxReconnectDelayMs,
      reconnectTimeMode: ReconnectionTimeMode.EXPONENTIAL,
      heartbeatIncoming: heartbeatMs,
      heartbeatOutgoing: heartbeatMs,
      onConnect: () => {
        if (stopped) return;
        client.subscribe(topic, handleMessage);
        setStatus(REALTIME_STATUS.CONNECTED);
      },
      onStompError: (frame) => {
        console.warn('[realtime] STOMP error', frame?.headers?.message || '');
        setStatus(REALTIME_STATUS.ERROR);
      },
      onWebSocketError: () => {
        setStatus(REALTIME_STATUS.ERROR);
      },
      onWebSocketClose: () => {
        if (status !== REALTIME_STATUS.ERROR) setStatus(REALTIME_STATUS.DISCONNECTED);
      },
    });
    setStatus(REALTIME_STATUS.CONNECTING);
    client.activate();
  };

  const stop = () => {
    if (stopped) return;
    stopped = true;
    if (client) {
      // deactivate() also cancels any scheduled reconnect.
      Promise.resolve(client.deactivate()).catch(noop);
    }
  };

  return { start, stop };
}

export default createRealtimeClient;
