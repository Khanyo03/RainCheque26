import { describe, it, expect, vi, beforeEach } from 'vitest';
import { act, renderHook } from '@testing-library/react';

const rt = vi.hoisted(() => ({ created: [] }));

vi.mock('../services/realtimeClient', async () => {
  const actual = await vi.importActual('../services/realtimeClient');
  return {
    ...actual,
    createRealtimeClient: vi.fn((options) => {
      const client = { options, start: vi.fn(), stop: vi.fn() };
      rt.created.push(client);
      return client;
    }),
  };
});

import { createRealtimeClient } from '../services/realtimeClient';
import useDiscoveryLiveUpdates from './useDiscoveryLiveUpdates';

const WS_URL = 'ws://localhost:8081/ws';
const last = () => rt.created.at(-1);
const emitStatus = (s) => act(() => last().options.onStatusChange(s));

describe('useDiscoveryLiveUpdates', () => {
  beforeEach(() => {
    rt.created.length = 0;
    createRealtimeClient.mockClear();
  });

  it('creates nothing and reports disabled when disabled', () => {
    const { result } = renderHook(() => useDiscoveryLiveUpdates({ enabled: false, url: WS_URL, onUpdate: vi.fn() }));
    expect(result.current.status).toBe('disabled');
    expect(createRealtimeClient).not.toHaveBeenCalled();
  });

  it('creates nothing without a url', () => {
    const { result } = renderHook(() => useDiscoveryLiveUpdates({ enabled: true, url: '', onUpdate: vi.fn() }));
    expect(result.current.status).toBe('disabled');
    expect(createRealtimeClient).not.toHaveBeenCalled();
  });

  it('starts on mount, follows status, and stops on unmount', () => {
    const { result, unmount } = renderHook(() =>
      useDiscoveryLiveUpdates({ enabled: true, url: WS_URL, onUpdate: vi.fn(), heartbeatMs: 10000 })
    );
    expect(rt.created).toHaveLength(1);
    expect(last().options).toMatchObject({ url: WS_URL, heartbeatMs: 10000 });
    expect(last().start).toHaveBeenCalledTimes(1);
    expect(result.current.status).toBe('connecting');

    emitStatus('connected');
    expect(result.current.status).toBe('connected');
    emitStatus('disconnected');
    expect(result.current.status).toBe('disconnected');

    unmount();
    expect(last().stop).toHaveBeenCalledTimes(1);
  });

  it('stops the client and reports disabled when turned off', () => {
    const { result, rerender } = renderHook((props) => useDiscoveryLiveUpdates(props), {
      initialProps: { enabled: true, url: WS_URL },
    });
    emitStatus('connected');
    rerender({ enabled: false, url: WS_URL });
    expect(rt.created[0].stop).toHaveBeenCalledTimes(1);
    expect(result.current.status).toBe('disabled');
  });

  it('calls the latest onUpdate without recreating the client', () => {
    const first = vi.fn();
    const second = vi.fn();
    const { rerender } = renderHook((props) => useDiscoveryLiveUpdates(props), {
      initialProps: { enabled: true, url: WS_URL, onUpdate: first },
    });
    rerender({ enabled: true, url: WS_URL, onUpdate: second });
    expect(rt.created).toHaveLength(1);
    const update = { type: 'EVENT_REMOVED', eventId: 1, version: 2, occurredAt: null, summary: null };
    act(() => last().options.onUpdate(update));
    expect(first).not.toHaveBeenCalled();
    expect(second).toHaveBeenCalledWith(update);
  });

  it('calls onReconnect on later connects only, using the latest callback', () => {
    const early = vi.fn();
    const onReconnect = vi.fn();
    const { rerender } = renderHook((props) => useDiscoveryLiveUpdates(props), {
      initialProps: { enabled: true, url: WS_URL, onReconnect: early },
    });
    emitStatus('connected');
    expect(early).not.toHaveBeenCalled();

    rerender({ enabled: true, url: WS_URL, onReconnect });
    emitStatus('disconnected');
    emitStatus('connected');
    expect(onReconnect).toHaveBeenCalledTimes(1);
    emitStatus('error');
    emitStatus('connected');
    expect(onReconnect).toHaveBeenCalledTimes(2);
    expect(early).not.toHaveBeenCalled();
  });

  it('ignores callbacks after unmount', () => {
    const onUpdate = vi.fn();
    const { unmount } = renderHook(() => useDiscoveryLiveUpdates({ enabled: true, url: WS_URL, onUpdate }));
    const { options } = last();
    unmount();
    options.onStatusChange('connected');
    options.onUpdate({ eventId: 1 });
    expect(onUpdate).not.toHaveBeenCalled();
  });
});
