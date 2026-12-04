import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';

// Fake stompjs Client: records its config and lets tests fire the callbacks.
const stomp = vi.hoisted(() => ({ instances: [] }));

vi.mock('@stomp/stompjs', () => {
  class Client {
    constructor(config) {
      this.config = config;
      this.subscriptions = [];
      this.activate = vi.fn();
      this.deactivate = vi.fn(() => Promise.resolve());
      this.publish = vi.fn();
      this.subscribe = vi.fn((destination, callback) => {
        this.subscriptions.push({ destination, callback });
        return { unsubscribe: vi.fn() };
      });
      stomp.instances.push(this);
    }

    // Test helpers
    connect() {
      this.config.onConnect({});
    }

    deliver(body) {
      this.subscriptions.forEach((s) => s.callback({ body }));
    }
  }
  return { Client, ReconnectionTimeMode: { LINEAR: 0, EXPONENTIAL: 1 } };
});

import { createRealtimeClient, parseDiscoveryUpdate } from './realtimeClient';

const upsert = {
  type: 'EVENT_UPSERTED',
  eventId: 42,
  version: 3,
  occurredAt: '2026-11-01T09:30:12.345678Z',
  summary: { id: 42, version: 3, title: 'Summer Fest', latitude: -33.9, longitude: 18.4 },
};
const removal = { type: 'EVENT_REMOVED', eventId: 42, version: 4, occurredAt: '2026-11-02T08:00:00Z', summary: null };

const setup = (options = {}) => {
  const onUpdate = vi.fn();
  const onStatusChange = vi.fn();
  const rt = createRealtimeClient({ url: 'ws://localhost:8081/ws', onUpdate, onStatusChange, ...options });
  rt.start();
  const client = stomp.instances.at(-1);
  return { rt, client, onUpdate, onStatusChange, statuses: () => onStatusChange.mock.calls.map((c) => c[0]) };
};

describe('parseDiscoveryUpdate', () => {
  it('parses upserts and removals', () => {
    expect(parseDiscoveryUpdate(JSON.stringify(upsert))).toEqual(upsert);
    expect(parseDiscoveryUpdate(JSON.stringify(removal))).toEqual(removal);
  });

  it('drops a summary sent with a removal', () => {
    expect(parseDiscoveryUpdate(JSON.stringify({ ...removal, summary: { id: 42 } })).summary).toBeNull();
  });

  it.each([
    ['not json', '{oops'],
    ['empty', ''],
    ['undefined', undefined],
    ['array', '[]'],
    ['null', 'null'],
    ['unknown type', JSON.stringify({ ...upsert, type: 'EVENT_DELETED' })],
    ['missing eventId', JSON.stringify({ ...upsert, eventId: undefined })],
    ['string version', JSON.stringify({ ...upsert, version: '3' })],
    ['upsert without summary', JSON.stringify({ ...upsert, summary: null })],
  ])('returns null for %s', (_label, body) => {
    expect(parseDiscoveryUpdate(body)).toBeNull();
  });
});

describe('createRealtimeClient', () => {
  let warn;

  beforeEach(() => {
    stomp.instances.length = 0;
    warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
  });

  afterEach(() => {
    warn.mockRestore();
  });

  it('does nothing until start()', () => {
    createRealtimeClient({ url: 'ws://x/ws' });
    expect(stomp.instances).toHaveLength(0);
  });

  it('configures the native broker URL, heartbeats and capped exponential reconnect', () => {
    const { client } = setup({ reconnectDelayMs: 5000, maxReconnectDelayMs: 30000, heartbeatMs: 10000 });
    expect(client.config).toMatchObject({
      brokerURL: 'ws://localhost:8081/ws',
      reconnectDelay: 5000,
      maxReconnectDelay: 30000,
      reconnectTimeMode: 1,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
    });
    expect(client.activate).toHaveBeenCalledTimes(1);
  });

  it('subscribes to the discovery topic on connect and reports connected', () => {
    const { client, statuses } = setup();
    expect(statuses()).toEqual(['connecting']);
    expect(client.subscribe).not.toHaveBeenCalled();
    client.connect();
    expect(client.subscribe).toHaveBeenCalledTimes(1);
    expect(client.subscribe.mock.calls[0][0]).toBe('/topic/discovery/events');
    expect(statuses()).toEqual(['connecting', 'connected']);
  });

  it('passes parsed messages to onUpdate and ignores malformed ones', () => {
    const { client, onUpdate } = setup();
    client.connect();
    client.deliver(JSON.stringify(upsert));
    client.deliver('{not json');
    client.deliver(JSON.stringify({ hello: 'world' }));
    client.deliver(JSON.stringify(removal));
    expect(onUpdate.mock.calls.map((c) => c[0])).toEqual([upsert, removal]);
    expect(warn).toHaveBeenCalledTimes(2);
  });

  it('keeps the connection when onUpdate throws', () => {
    const error = vi.spyOn(console, 'error').mockImplementation(() => {});
    const { client, onUpdate } = setup();
    onUpdate.mockImplementationOnce(() => {
      throw new Error('boom');
    });
    client.connect();
    expect(() => client.deliver(JSON.stringify(upsert))).not.toThrow();
    client.deliver(JSON.stringify(removal));
    expect(onUpdate).toHaveBeenCalledTimes(2);
    expect(error).toHaveBeenCalledTimes(1);
    error.mockRestore();
  });

  it('reports disconnected on close and connected again on reconnect', () => {
    const { client, statuses } = setup();
    client.connect();
    client.config.onWebSocketClose({});
    client.connect();
    expect(statuses()).toEqual(['connecting', 'connected', 'disconnected', 'connected']);
    // A fresh subscription per STOMP session.
    expect(client.subscribe).toHaveBeenCalledTimes(2);
  });

  it('reports error on a STOMP ERROR frame and keeps it through the following close', () => {
    const { client, statuses } = setup();
    client.connect();
    client.config.onStompError({ headers: { message: 'denied' } });
    client.config.onWebSocketClose({});
    expect(statuses()).toEqual(['connecting', 'connected', 'error']);
    client.connect();
    expect(statuses().at(-1)).toBe('connected');
  });

  it('reports error when the handshake fails (e.g. endpoint missing)', () => {
    const { client, statuses } = setup();
    client.config.onWebSocketError({});
    client.config.onWebSocketClose({});
    expect(statuses()).toEqual(['connecting', 'error']);
  });

  it('stop() deactivates and silences later callbacks', () => {
    const { rt, client, onStatusChange } = setup();
    client.connect();
    onStatusChange.mockClear();
    rt.stop();
    rt.stop();
    expect(client.deactivate).toHaveBeenCalledTimes(1);
    client.config.onWebSocketClose({});
    expect(onStatusChange).not.toHaveBeenCalled();
    rt.start();
    expect(stomp.instances).toHaveLength(1);
  });

  it('never publishes', () => {
    const { client } = setup();
    client.connect();
    client.deliver(JSON.stringify(upsert));
    client.config.onWebSocketClose({});
    client.connect();
    expect(client.publish).not.toHaveBeenCalled();
  });
});
