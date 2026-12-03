import { renderHook, act } from '@testing-library/react';
import { vi } from 'vitest';
import useDebouncedCallback from './useDebouncedCallback';

describe('useDebouncedCallback', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('calls fn once with the last arguments after the delay', () => {
    const fn = vi.fn();
    const { result } = renderHook(() => useDebouncedCallback(fn, 400));
    act(() => {
      result.current.run(1);
      vi.advanceTimersByTime(100);
      result.current.run(2);
      vi.advanceTimersByTime(100);
      result.current.run(3);
    });
    expect(fn).not.toHaveBeenCalled();
    act(() => { vi.advanceTimersByTime(399); });
    expect(fn).not.toHaveBeenCalled();
    act(() => { vi.advanceTimersByTime(1); });
    expect(fn).toHaveBeenCalledTimes(1);
    expect(fn).toHaveBeenCalledWith(3);
  });

  it('cancel prevents the call', () => {
    const fn = vi.fn();
    const { result } = renderHook(() => useDebouncedCallback(fn, 400));
    act(() => { result.current.run('a'); result.current.cancel(); });
    act(() => { vi.advanceTimersByTime(1000); });
    expect(fn).not.toHaveBeenCalled();
  });

  it('flush runs the pending call immediately, once', () => {
    const fn = vi.fn();
    const { result } = renderHook(() => useDebouncedCallback(fn, 400));
    act(() => { result.current.run('a'); result.current.flush(); });
    expect(fn).toHaveBeenCalledWith('a');
    act(() => { vi.advanceTimersByTime(1000); });
    expect(fn).toHaveBeenCalledTimes(1);
  });

  it('clears the timer on unmount', () => {
    const fn = vi.fn();
    const { result, unmount } = renderHook(() => useDebouncedCallback(fn, 400));
    act(() => { result.current.run('a'); });
    unmount();
    act(() => { vi.advanceTimersByTime(1000); });
    expect(fn).not.toHaveBeenCalled();
  });

  it('uses the latest fn', () => {
    const first = vi.fn();
    const second = vi.fn();
    const { result, rerender } = renderHook(({ fn }) => useDebouncedCallback(fn, 400), {
      initialProps: { fn: first },
    });
    act(() => { result.current.run('x'); });
    rerender({ fn: second });
    act(() => { vi.advanceTimersByTime(400); });
    expect(first).not.toHaveBeenCalled();
    expect(second).toHaveBeenCalledWith('x');
  });
});
