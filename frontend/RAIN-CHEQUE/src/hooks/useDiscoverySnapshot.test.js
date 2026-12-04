import { renderHook, act, waitFor } from '@testing-library/react';
import { vi } from 'vitest';

vi.mock('../services/discoveryService', async () => {
  const actual = await vi.importActual('../services/discoveryService');
  return { ...actual, searchEventsInBounds: vi.fn() };
});

import { searchEventsInBounds } from '../services/discoveryService';
import useDiscoverySnapshot from './useDiscoverySnapshot';

const bounds = { north: -25, south: -27, east: 29, west: 27 };

const deferred = () => {
  let resolve, reject;
  const promise = new Promise((res, rej) => { resolve = res; reject = rej; });
  return { promise, resolve, reject };
};

describe('useDiscoverySnapshot', () => {
  beforeEach(() => {
    searchEventsInBounds.mockReset();
  });

  it('sets items on success', async () => {
    searchEventsInBounds.mockResolvedValue({ items: [{ id: 1 }], truncated: true, limit: 100 });
    const { result } = renderHook(() => useDiscoverySnapshot());
    await act(async () => { await result.current.requestSnapshot(bounds, {}); });
    expect(result.current.status).toBe('success');
    expect(result.current.items).toEqual([{ id: 1 }]);
    expect(result.current.truncated).toBe(true);
    expect(searchEventsInBounds.mock.calls[0][0]).toEqual(bounds);
  });

  it('aborts the first request and ignores its late resolution', async () => {
    const first = deferred();
    const second = deferred();
    searchEventsInBounds.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise);
    const { result } = renderHook(() => useDiscoverySnapshot());

    let p1, p2;
    act(() => { p1 = result.current.requestSnapshot(bounds, {}); });
    const firstSignal = searchEventsInBounds.mock.calls[0][1].signal;
    act(() => { p2 = result.current.requestSnapshot(bounds, {}); });
    expect(firstSignal.aborted).toBe(true);

    await act(async () => { second.resolve({ items: [{ id: 2 }] }); await p2; });
    await act(async () => { first.resolve({ items: [{ id: 1 }] }); await p1; });
    expect(result.current.items).toEqual([{ id: 2 }]);
    expect(result.current.status).toBe('success');
  });

  it('ignores aborted errors from a superseded request', async () => {
    const first = deferred();
    searchEventsInBounds.mockReturnValueOnce(first.promise).mockResolvedValueOnce({ items: [{ id: 3 }] });
    const { result } = renderHook(() => useDiscoverySnapshot());
    let p1;
    act(() => { p1 = result.current.requestSnapshot(bounds, {}); });
    await act(async () => { await result.current.requestSnapshot(bounds, {}); });
    await act(async () => { first.reject({ name: 'CanceledError' }); await p1; });
    expect(result.current.status).toBe('success');
    expect(result.current.error).toBeNull();
  });

  it('aborts the in-flight request on unmount', () => {
    searchEventsInBounds.mockReturnValue(deferred().promise);
    const { result, unmount } = renderHook(() => useDiscoverySnapshot());
    act(() => { result.current.requestSnapshot(bounds, {}); });
    const signal = searchEventsInBounds.mock.calls[0][1].signal;
    expect(signal.aborted).toBe(false);
    unmount();
    expect(signal.aborted).toBe(true);
  });

  it('sets error state on failure', async () => {
    searchEventsInBounds.mockImplementation(() =>
      Promise.reject(Object.assign(new Error('Request failed'), { response: { status: 500, data: { message: 'boom' } } }))
    );
    const { result } = renderHook(() => useDiscoverySnapshot());
    await act(async () => { await result.current.requestSnapshot(bounds, {}); });
    await waitFor(() => expect(result.current.status).toBe('error'));
    expect(result.current.error).toMatchObject({ kind: 'server', message: 'boom' });
  });

  it('applyToItems changes the shown items and truncated flag', async () => {
    searchEventsInBounds.mockResolvedValue({ items: [{ id: 1 }], truncated: false, limit: 2 });
    const { result } = renderHook(() => useDiscoverySnapshot());
    await act(async () => { await result.current.requestSnapshot(bounds, {}); });

    let seen;
    act(() => {
      result.current.applyToItems((snap) => { seen = snap; return { items: [...snap.items, { id: 2 }] }; });
    });
    expect(seen).toMatchObject({ items: [{ id: 1 }], limit: 2, truncated: false, status: 'success' });
    expect(result.current.items).toEqual([{ id: 1 }, { id: 2 }]);

    // Two updates in one tick: the second sees the first one's result.
    act(() => {
      result.current.applyToItems((snap) => ({ items: snap.items.filter((i) => i.id !== 1) }));
      result.current.applyToItems((snap) => ({ items: snap.items, truncated: snap.items.length === 1 }));
    });
    expect(result.current.items).toEqual([{ id: 2 }]);
    expect(result.current.truncated).toBe(true);
  });

  it('applyToItems keeps the same state when the function returns null or the same items', async () => {
    searchEventsInBounds.mockResolvedValue({ items: [{ id: 1 }] });
    const { result } = renderHook(() => useDiscoverySnapshot());
    await act(async () => { await result.current.requestSnapshot(bounds, {}); });
    const before = result.current.items;
    let changed;
    act(() => { changed = result.current.applyToItems(() => null); });
    expect(changed).toBe(false);
    act(() => { changed = result.current.applyToItems((snap) => ({ items: snap.items })); });
    expect(changed).toBe(false);
    expect(result.current.items).toBe(before);
  });

  it('applyToItems does nothing before a snapshot or while zoomed out', async () => {
    const fn = vi.fn(() => ({ items: [{ id: 9 }] }));
    const { result } = renderHook(() => useDiscoverySnapshot({ maxBoundsSpanDegrees: 5 }));
    act(() => { result.current.applyToItems(fn); });
    await act(async () => { await result.current.requestSnapshot({ north: 10, south: 0, east: 3, west: 0 }, {}); });
    act(() => { result.current.applyToItems(fn); });
    expect(fn).not.toHaveBeenCalled();
    expect(result.current.items).toEqual([]);
  });

  it('a snapshot that lands after a live change replaces the items and calls onSnapshot', async () => {
    searchEventsInBounds.mockResolvedValueOnce({ items: [{ id: 1, version: 1 }] });
    const pending = deferred();
    searchEventsInBounds.mockReturnValueOnce(pending.promise);
    const onSnapshot = vi.fn();
    const { result } = renderHook(() => useDiscoverySnapshot({ onSnapshot }));
    await act(async () => { await result.current.requestSnapshot(bounds, {}); });
    expect(onSnapshot).toHaveBeenLastCalledWith([{ id: 1, version: 1 }], { items: [{ id: 1, version: 1 }] });

    let p;
    act(() => { p = result.current.requestSnapshot(bounds, {}); });
    expect(result.current.status).toBe('loading');
    // Applied while the request is in flight.
    act(() => { result.current.applyToItems((snap) => ({ items: [...snap.items, { id: 2, version: 1 }] })); });
    expect(result.current.items).toEqual([{ id: 1, version: 1 }, { id: 2, version: 1 }]);

    await act(async () => { pending.resolve({ items: [{ id: 3, version: 4 }] }); await p; });
    expect(result.current.items).toEqual([{ id: 3, version: 4 }]);
    expect(onSnapshot).toHaveBeenCalledTimes(2);
    expect(onSnapshot).toHaveBeenLastCalledWith([{ id: 3, version: 4 }], { items: [{ id: 3, version: 4 }] });
  });

  it('skips the call and sets zoomInRequired when bounds are too wide', async () => {
    const { result } = renderHook(() => useDiscoverySnapshot({ maxBoundsSpanDegrees: 5 }));
    await act(async () => { await result.current.requestSnapshot({ north: 10, south: 0, east: 3, west: 0 }, {}); });
    expect(result.current.status).toBe('zoomInRequired');
    expect(searchEventsInBounds).not.toHaveBeenCalled();
  });
});
