import { useCallback, useEffect, useRef } from 'react';

// Trailing-edge debounce. Always invokes the LATEST fn (kept in a ref), and
// clears any pending timer on unmount. The returned functions are stable.
//   run(...args) schedule fn(...args) after delayMs of quiet; later calls reset the timer
//   cancel()     drop the pending call, if any
//   flush()      run the pending call now, if any
export default function useDebouncedCallback(fn, delayMs) {
  const fnRef = useRef(fn);
  const delayRef = useRef(delayMs);
  const timerRef = useRef(null);
  const argsRef = useRef(null);

  // Updated on every render so a pending timer never calls a stale closure.
  fnRef.current = fn;
  delayRef.current = delayMs;

  const cancel = useCallback(() => {
    if (timerRef.current !== null) clearTimeout(timerRef.current);
    timerRef.current = null;
    argsRef.current = null;
  }, []);

  const run = useCallback((...args) => {
    if (timerRef.current !== null) clearTimeout(timerRef.current);
    argsRef.current = args;
    timerRef.current = setTimeout(() => {
      const pending = argsRef.current;
      timerRef.current = null;
      argsRef.current = null;
      if (pending) fnRef.current(...pending);
    }, Math.max(0, Number(delayRef.current) || 0));
  }, []);

  const flush = useCallback(() => {
    if (timerRef.current === null) return;
    const pending = argsRef.current;
    clearTimeout(timerRef.current);
    timerRef.current = null;
    argsRef.current = null;
    if (pending) fnRef.current(...pending);
  }, []);

  useEffect(() => cancel, [cancel]);

  return { run, cancel, flush };
}
